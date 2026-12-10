# -*- coding: utf-8 -*-
"""
金凤凰 流媒体节点一键部署 · 图形界面（SRS / SRT直推 / ToDesk）

把同目录（或打包内置）的部署脚本传到新机，以 root 跑起来，把日志实时显示出来。
  - SRS 节点    → srs-node-install.sh（源码编译 SRS，登记 stream_ip_config）
  - SRT直推节点 → srt-node-install.sh（MediaMTX，登记 srt_node）；exe 旁边有
                  mediamtx_<版本>_linux_<amd64|arm64>.tar.gz 时先传到新机 /root/，新机就不用去 GitHub 下载
  - ToDesk 节点 → todesk-node-install.sh（coturn，PC 远程控制的打洞 / 中转）。可以装在已有的 SRS / SRT 节点上。
                  和前两种不一样的地方：脚本跑完后，本程序再从这台电脑（节点外面）验证一遍
                  （STUN、临时账号申请中转地址、中转端口收发、错密码被拒），全过了才把节点勾上「ToDesk」。
部署逻辑都在脚本里；密码 / 密钥只写进新机 /root 下 0600 临时文件，跑完（或断开）即删，不进日志。

打包：见同目录 build.bat
"""
import base64
import datetime as _dt
import hashlib
import hmac
import json
import os
import re
import shlex
import socket
import struct
import sys
import threading
import time
import tkinter as tk
from tkinter import messagebox, ttk
from tkinter.scrolledtext import ScrolledText

import paramiko

APP_TITLE = "流媒体节点一键部署（SRS / SRT / ToDesk）"
SRS_SCRIPT = "srs-node-install.sh"
SRT_SCRIPT = "srt-node-install.sh"
TD_SCRIPT = "todesk-node-install.sh"
SCRIPTS = {"srs": SRS_SCRIPT, "srt": SRT_SCRIPT, "todesk": TD_SCRIPT}
DEFAULT_MAIN = "116.62.108.92"
TURN_PORT = 3478                               # 和 todesk-node-install.sh、后端 TodeskTurnService.PORT 一致
TURN_MIN_PORT, TURN_MAX_PORT = 49160, 49999    # 和 todesk-node-install.sh 一致
REMOTE_TURN_SECRET = "/root/.srs_deploy_turn_secret"
TD_RC_OUTSIDE, TD_RC_TICK = 1001, 1002         # 本程序自己的结果码（脚本的返回值到不了这么大）：外面验证没过 / 要勾 ToDesk 但没勾上
HOST_RE = re.compile(r"[A-Za-z0-9.\-]+")
TURN_SECRET_RE = re.compile(r"[A-Za-z0-9_\-]{16,}")   # 和脚本里对密钥的检查一致
# 主服务器上执行 SQL：SQL 从标准输入给，不拼进命令行
MAIN_MYSQL = ("docker exec -i ai-device-mysql sh -c "
              "'exec mysql --default-character-set=utf8mb4 -uroot -p\"$MYSQL_ROOT_PASSWORD\" -N -B ai_device_control'")
MTX_VERSION = "v1.21.1"  # 必须是 srt-node-install.sh 里内置了 sha256 的版本
MTX_ARCH = {"x86_64": "amd64", "amd64": "amd64", "aarch64": "arm64", "arm64": "arm64",
            "armv7l": "armv7", "armv7": "armv7"}
REMOTE_RUNNER = "/root/.srs_deploy_runner.sh"
REMOTE_PW = "/root/.srs_deploy_pw"
REMOTE_MAIN_PW = "/root/.srs_deploy_main_pw"
ANSI_RE = re.compile(r"\x1b\[[0-9;]*[A-Za-z]")
UINT_RE = re.compile(r"[0-9]+")


def app_dir() -> str:
    """exe 所在目录（PyInstaller）或脚本目录"""
    if getattr(sys, "frozen", False):
        return os.path.dirname(sys.executable)
    return os.path.dirname(os.path.abspath(__file__))


def bundled_dir() -> str:
    return getattr(sys, "_MEIPASS", app_dir())


def load_script_bytes(name: str) -> tuple[bytes, str]:
    """优先用 exe 旁边的脚本（方便改脚本不重打包），否则用打包内置的"""
    side = os.path.join(app_dir(), name)
    inner = os.path.join(bundled_dir(), name)
    path = side if os.path.isfile(side) else inner
    with open(path, "rb") as f:
        data = f.read()
    data = data.replace(b"\r\n", b"\n")  # Windows 传上去常带 CRLF，这里先修
    src = "exe 同目录" if path == side else "内置"
    return data, f"{src} {path}"


def find_tarball(arch: str) -> str | None:
    name = f"mediamtx_{MTX_VERSION}_linux_{arch}.tar.gz"
    for d in (app_dir(), bundled_dir()):
        p = os.path.join(d, name)
        if os.path.isfile(p):
            return p
    return None


def build_runner(env_lines: list[str], remote_script: str, mode: str) -> str:
    """新机上实际执行的包装脚本：导出参数 → 跑部署脚本 → 无论成功/失败/断开都删掉密码文件和自己"""
    arg = "verify" if mode == "verify" else ""
    cleanup = f"rm -f {REMOTE_PW} {REMOTE_MAIN_PW} {REMOTE_TURN_SECRET} {REMOTE_RUNNER}"
    return ("#!/bin/bash\n"
            f"trap '{cleanup}' EXIT\n"
            "trap 'exit 129' HUP INT TERM\n"  # SSH 断开 / 关窗口时也走 EXIT 删密码文件
            "cd /root\n" + "\n".join(env_lines) +
            f"\nbash {remote_script} {arg}\nexit $?\n")


# ---------------- 主服务器（ToDesk：读中转密钥、勾 ToDesk） ----------------
def main_sql(main_host: str, main_pw: str, sql: str) -> list[list[str]]:
    """在主服务器的库里跑一段 SQL，返回每行按制表符拆开的结果。出错抛 RuntimeError（错误信息里不会有密钥）。"""
    cli = paramiko.SSHClient()
    cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
    try:
        cli.connect(main_host, port=22, username="root", password=main_pw, timeout=20,
                    banner_timeout=30, auth_timeout=30, allow_agent=False, look_for_keys=False)
    except paramiko.AuthenticationException:
        raise RuntimeError("主服务器 root 密码不对") from None
    try:
        stdin, out, err = cli.exec_command(MAIN_MYSQL, timeout=40)
        stdin.write(sql)
        stdin.flush()
        stdin.channel.shutdown_write()
        o = out.read().decode("utf-8", "replace")
        e = err.read().decode("utf-8", "replace")
        rc = out.channel.recv_exit_status()
    finally:
        cli.close()
    e = " ".join(ln.strip() for ln in e.splitlines() if ln.strip() and "Using a password" not in ln)
    if rc != 0 or e:
        raise RuntimeError(f"主服务器上执行 SQL 失败（返回 {rc}）：{e[:240]}")
    return [ln.split("\t") for ln in o.splitlines() if ln.strip()]


def fetch_turn_secret(main_host: str, main_pw: str) -> str:
    rows = main_sql(main_host, main_pw, "SELECT config_value FROM system_config WHERE config_key='todesk.turn.secret';\n")
    s = rows[0][0].strip() if rows and rows[0] else ""
    if not s or s.upper() == "NULL":
        raise RuntimeError("后端还没生成中转密钥：用管理员登录总后台，打开一次「SRS节点管理」页面最下面的「ToDesk 节点」卡片，再来部署")
    if not TURN_SECRET_RE.fullmatch(s):
        raise RuntimeError("主服务器上的中转密钥格式不对（system_config 的 todesk.turn.secret）")
    return s


def todesk_rows(main_host: str, main_pw: str, host: str) -> list[dict]:
    """这台机器在两张节点表里的登记：[{pool, id, enabled, todesk}]，SRS 池在前"""
    sql = ("SELECT 'srs', id, CAST(IFNULL(enabled,0) AS UNSIGNED), CAST(IFNULL(todesk,0) AS UNSIGNED) "
           f"FROM stream_ip_config WHERE ip_address='{host}' "
           "UNION ALL SELECT 'srt', id, CAST(IFNULL(enabled,0) AS UNSIGNED), CAST(IFNULL(todesk,0) AS UNSIGNED) "
           f"FROM srt_node WHERE host='{host}';\n")
    return [{"pool": r[0], "id": int(r[1]), "enabled": r[2] == "1", "todesk": r[3] == "1"}
            for r in main_sql(main_host, main_pw, sql) if len(r) >= 4]


POOL_TABLE = {"srs": "stream_ip_config", "srt": "srt_node"}
POOL_PAGE = {"srs": "SRS节点管理", "srt": "SRT管理 → 节点管理"}


def todesk_tick(main_host: str, main_pw: str, host: str, say) -> bool:
    """把这台节点勾上 ToDesk（两张表里已登记、已启用的那一条；SRS 池优先，两边都有只勾一条就够）。
    返回 True = 现在是勾着的。后端每次都直接读库，勾上立刻生效。"""
    rows = todesk_rows(main_host, main_pw, host)
    if not rows:
        say(False, f"{host} 不在 SRS / SRT 节点表里，没法勾：ToDesk 节点只能从这两张表里已登记的节点里勾"
                   "（先用本程序把它部署成 SRS 或 SRT 节点，或者在总后台手工加一条）")
        return False
    on = [r for r in rows if r["enabled"] and r["todesk"]]
    if on:
        say(True, f"{host} 已经勾着 ToDesk（{POOL_PAGE[on[0]['pool']]} id {on[0]['id']}），不用再勾")
        return True
    live = [r for r in rows if r["enabled"]]
    if not live:
        say(False, f"{host} 在节点表里是停用的，停用的节点不会下发；先到总后台启用再勾 ToDesk")
        return False
    r = live[0]
    # 后端写这一列用的是北京时间；库容器的 NOW() 是 UTC，所以自己加 8 小时
    main_sql(main_host, main_pw, f"UPDATE {POOL_TABLE[r['pool']]} SET todesk=1, "
                                 f"updated_at=DATE_ADD(UTC_TIMESTAMP(6), INTERVAL 8 HOUR) WHERE id={r['id']};\n")
    if not any(x["enabled"] and x["todesk"] for x in todesk_rows(main_host, main_pw, host)):
        say(False, "改完回读，ToDesk 还是没勾上")
        return False
    say(True, f"已把 {host} 勾上 ToDesk（{POOL_PAGE[r['pool']]} id {r['id']}）。从现在起每次远程控制连接都会下发这台；"
              f"要撤回就到总后台「{POOL_PAGE[r['pool']]}」把它的 ToDesk 勾掉")
    return True


# ---------------- ToDesk：从本机（节点外面）验证用的最小 STUN / TURN 客户端 ----------------
_COOKIE = 0x2112A442


def _t_attr(t: int, v: bytes) -> bytes:
    return struct.pack("!HH", t, len(v)) + v + b"\x00" * ((4 - len(v) % 4) % 4)


def _t_xor_addr(ip: str, port: int) -> bytes:
    return (struct.pack("!BBH", 0, 1, port ^ (_COOKIE >> 16))
            + struct.pack("!I", struct.unpack("!I", socket.inet_aton(ip))[0] ^ _COOKIE))


def _t_unxor(v: bytes) -> tuple[str, int]:
    port = struct.unpack("!H", v[2:4])[0] ^ (_COOKIE >> 16)
    return socket.inet_ntoa(struct.pack("!I", struct.unpack("!I", v[4:8])[0] ^ _COOKIE)), port


def _t_build(mtype: int, attrs: list[bytes], key: bytes | None = None) -> tuple[bytes, bytes]:
    tid = os.urandom(12)
    body = b"".join(attrs)
    if key is not None:   # MESSAGE-INTEGRITY：长度字段先算上它自己（24 字节）再做 HMAC
        head = struct.pack("!HHI", mtype, len(body) + 24, _COOKIE) + tid
        body += _t_attr(0x0008, hmac.new(key, head + body, hashlib.sha1).digest())
    return struct.pack("!HHI", mtype, len(body), _COOKIE) + tid + body, tid


def _t_parse(data: bytes):
    """→ (消息类型, {属性号: 值}, 错误码或 None, 事务号)"""
    mtype, length = struct.unpack("!HH", data[:4])
    out, p = {}, 20
    while p + 4 <= min(20 + length, len(data)):
        t, ln = struct.unpack("!HH", data[p:p + 4])
        out.setdefault(t, data[p + 4:p + 4 + ln])
        p += 4 + ln + ((4 - ln % 4) % 4)
    err = None
    if 0x0009 in out and len(out[0x0009]) >= 4:
        err = (out[0x0009][2] & 7) * 100 + out[0x0009][3]
    return mtype, out, err, data[8:20]


class _TUdp:
    def __init__(self, ip: str):
        self.peer = (ip, TURN_PORT)
        self.s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self.s.settimeout(3)

    def send(self, msg: bytes):
        self.s.sendto(msg, self.peer)

    def recv(self) -> bytes:
        while True:
            d, a = self.s.recvfrom(4096)
            if a == self.peer:
                return d

    def close(self):
        self.s.close()


class _TTcp:
    def __init__(self, ip: str):
        self.s = socket.create_connection((ip, TURN_PORT), timeout=6)
        self.s.settimeout(6)

    def send(self, msg: bytes):
        self.s.sendall(msg)

    def _n(self, n: int) -> bytes:
        b = b""
        while len(b) < n:
            c = self.s.recv(n - len(b))
            if not c:
                raise ConnectionError("节点关了连接")
            b += c
        return b

    def recv(self) -> bytes:
        h = self._n(20)
        return h + self._n(struct.unpack("!H", h[2:4])[0])

    def close(self):
        self.s.close()


def _t_rpc(ch, mtype: int, attrs: list[bytes], key: bytes | None = None, tries: int = 3):
    msg, tid = _t_build(mtype, attrs, key)
    for _ in range(tries):
        ch.send(msg)
        try:
            while True:
                r = _t_parse(ch.recv())
                if r[3] == tid:
                    return r
        except socket.timeout:
            continue
    raise TimeoutError("节点没有应答")


def _t_allocate(ch, user: str, password: str):
    """申请一条中转地址 → (错误或 None, 中转地址, auth)。auth 给这条连接后面的请求用"""
    want_udp = _t_attr(0x0019, bytes([17, 0, 0, 0]))
    _, a, err, _ = _t_rpc(ch, 0x0003, [want_udp])
    if err != 401 or 0x0014 not in a or 0x0015 not in a:
        return f"不带账号时节点回的不是 401 而是 {err}", None, None
    realm, nonce = a[0x0014], a[0x0015]
    key = hashlib.md5(user.encode() + b":" + realm + b":" + password.encode()).digest()
    auth = ([_t_attr(0x0006, user.encode()), _t_attr(0x0014, realm), _t_attr(0x0015, nonce)], key)
    mt, a, err, _ = _t_rpc(ch, 0x0003, [want_udp] + auth[0], key)
    if err is not None or mt != 0x0103 or 0x0016 not in a:
        return err or f"意外的应答 0x{mt:04x}", None, None
    return None, _t_unxor(a[0x0016]), auth


def _t_release(ch, auth):
    try:
        _t_rpc(ch, 0x0004, [_t_attr(0x000D, struct.pack("!I", 0))] + auth[0], auth[1], tries=1)
    except Exception:  # noqa: BLE001
        pass


def turn_credential(secret: str, user: str) -> str:
    """和后端 TodeskTurnService.credential 同一个算法：base64(HMAC-SHA1(密钥, 用户名))"""
    return base64.b64encode(hmac.new(secret.encode(), user.encode(), hashlib.sha1).digest()).decode()


def _t_binding(sock: socket.socket, ip: str):
    msg, tid = _t_build(0x0001, [])
    for _ in range(3):
        sock.sendto(msg, (ip, TURN_PORT))
        try:
            d, _ = sock.recvfrom(2048)
            mt, a, _, rid = _t_parse(d)
            if rid == tid and mt == 0x0101 and 0x0020 in a:
                return _t_unxor(a[0x0020])
        except (socket.timeout, OSError):
            continue
    return None


def todesk_outside_check(node: str, secret: str | None, say) -> int:
    """从本机（节点外面）验证 ToDesk 节点，say(通过?, 文字) 逐条报告，返回没通过的条数。
    secret 为空时只测 STUN 和 TCP（账号相关的测不了）。"""
    bad = [0]

    def ok(s):
        say(True, s)

    def no(s):
        bad[0] += 1
        say(False, s)

    try:
        ip = socket.gethostbyname(node)
    except OSError as e:
        no(f"解析不了节点地址 {node}：{e}")
        return bad[0]
    sg = f"云安全组没放行？要放行 TCP {TURN_PORT}、UDP {TURN_PORT}、UDP {TURN_MIN_PORT}-{TURN_MAX_PORT}"

    b = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    b.settimeout(3)
    try:
        t0 = time.time()
        me = _t_binding(b, ip)
        if me:
            ok(f"UDP {TURN_PORT} 有 STUN 应答（{(time.time() - t0) * 1000:.0f} 毫秒）")
        else:
            no(f"UDP {TURN_PORT} 没有 STUN 应答（{sg}；也可能是这台电脑的网络出不了 UDP）")
        try:
            t0 = time.time()
            socket.create_connection((ip, TURN_PORT), timeout=6).close()
            ok(f"TCP {TURN_PORT} 连得上（{(time.time() - t0) * 1000:.0f} 毫秒）")
        except OSError as e:
            no(f"TCP {TURN_PORT} 连不上：{e}（{sg}）")
        if not secret:
            say(None, "没有中转密钥，临时账号 / 中转端口这几条没测（填上中转密钥或主服务器密码再点「仅核对」）")
            return bad[0]
        if not me:
            return bad[0]

        # 临时账号（和后端发给 PC 的是同一个算法）申请中转地址：UDP 接入、TCP 接入各一次
        u, relay, auth = None, None, None
        user = f"{int(time.time()) + 600}:deploytool"
        try:
            u = _TUdp(ip)
            err, relay, auth = _t_allocate(u, user, turn_credential(secret, user))
            if err is not None:
                no(f"临时账号申请中转地址失败（UDP 接入）：{err}"
                   + ("（401 = 密钥和节点上的不一样，或节点时间不准）" if err == 401 else ""))
            elif relay[0] != ip or not TURN_MIN_PORT <= relay[1] <= TURN_MAX_PORT:
                no(f"申请到的中转地址不对：{relay[0]}:{relay[1]}（应是 {ip} 的 {TURN_MIN_PORT}-{TURN_MAX_PORT}；"
                   "IP 不对多半是节点的公网 IP 没认对，填上「公网 IP」重新部署）")
                relay = None
            else:
                ok(f"临时账号申请到中转地址 {relay[0]}:{relay[1]}（UDP 接入）")
        except Exception as e:  # noqa: BLE001
            no(f"临时账号申请中转地址（UDP 接入）：{type(e).__name__}: {e}")
        try:
            t = _TTcp(ip)
            try:
                ut = f"{int(time.time()) + 600}:deploytool-tcp"
                err, rt, at = _t_allocate(t, ut, turn_credential(secret, ut))
                if err is None:
                    ok(f"临时账号申请到中转地址 {rt[0]}:{rt[1]}（TCP 接入）")
                    _t_release(t, at)
                else:
                    no(f"临时账号申请中转地址失败（TCP 接入）：{err}")
            finally:
                t.close()
        except Exception as e:  # noqa: BLE001
            no(f"临时账号申请中转地址（TCP 接入）：{type(e).__name__}: {e}")

        # 中转端口：另一个 UDP 口往中转地址发包，应经节点转到客户端；再经节点发回去
        if relay and auth:
            try:
                _, _, err, _ = _t_rpc(u, 0x0008, [_t_attr(0x0012, _t_xor_addr(me[0], me[1]))] + auth[0], auth[1])
                if err is not None:
                    no(f"给本机公网 IP 开转发许可失败：{err}")
                else:
                    src = None
                    u.s.settimeout(2)
                    for _ in range(4):
                        b.sendto(b"todesk-probe-in", relay)
                        try:
                            mt, a, _, _ = _t_parse(u.recv())
                            if mt == 0x0017 and a.get(0x0013) == b"todesk-probe-in":
                                src = _t_unxor(a[0x0012])
                                break
                        except socket.timeout:
                            continue
                    if not src:
                        no(f"往中转地址 {relay[0]}:{relay[1]} 发包，没有经节点转回来（{sg}）")
                    else:
                        ok(f"外面 → 中转端口 {relay[1]} → 经节点转到客户端：收到")
                        msg, _ = _t_build(0x0016, [_t_attr(0x0012, _t_xor_addr(src[0], src[1])),
                                                   _t_attr(0x0013, b"todesk-probe-out")])
                        back = False
                        for _ in range(4):
                            u.send(msg)
                            try:
                                d, a = b.recvfrom(2048)
                                if d == b"todesk-probe-out" and a == relay:
                                    back = True
                                    break
                            except socket.timeout:
                                continue
                        (ok if back else no)("客户端 → 经节点 → 从中转端口发到外面：" + ("收到" if back else "没收到"))
            except Exception as e:  # noqa: BLE001
                no(f"中转端口收发：{type(e).__name__}: {e}")
        if u:
            if auth:
                _t_release(u, auth)
            u.close()

        # 错的密码、过期的账号必须被拒
        old = f"{int(time.time()) - 60}:deploytool-old"
        for name, usr, pw in (("错的密码", f"{int(time.time()) + 600}:deploytool-bad", "wrong-password"),
                              ("过期的账号", old, turn_credential(secret, old))):
            try:
                x = _TUdp(ip)
                try:
                    err, r, a = _t_allocate(x, usr, pw)
                    if err is None:
                        no(f"{name}也申请到了中转地址（鉴权没生效！）")
                        _t_release(x, a)
                    elif err == 401:
                        ok(f"{name}申请不到中转地址")
                    else:
                        no(f"{name}：节点回的不是 401 而是 {err}")
                finally:
                    x.close()
            except Exception as e:  # noqa: BLE001
                no(f"{name}：{type(e).__name__}: {e}")
    finally:
        b.close()
    return bad[0]


CONF_PATH = os.path.join(app_dir(), "srs-deploy-tool.json")
# 记住的输入项（不存密码 / 密钥）：json 键 → 控件变量名
CONF_VARS = (("kind", "v_kind"), ("host", "v_host"), ("port", "v_port"), ("main", "v_main"),
             ("old", "v_old"), ("remark", "v_remark"), ("prio", "v_prio"), ("max", "v_max"),
             ("srt_name", "v_srt_name"), ("srt_prio", "v_srt_prio"), ("srt_max", "v_srt_max"),
             ("srt_bw", "v_srt_bw"), ("srt_remark", "v_srt_remark"), ("td_mbps", "v_td_mbps"))


class App(tk.Tk):
    def __init__(self):
        super().__init__()
        self.title(APP_TITLE)
        ico = os.path.join(bundled_dir(), "srs-node-deploy.ico")
        if os.path.isfile(ico):
            try:
                self.iconbitmap(default=ico)
            except tk.TclError:
                pass
        self.geometry("960x760")
        self.minsize(820, 560)
        self.running = False
        self.log_fp = None
        self._scrub: list[str] = []   # 日志里要打码的字符串（中转密钥）；脚本本来就不打印它，这里只是兜底
        self._build()
        self._load_conf()
        self._on_kind()
        self.protocol("WM_DELETE_WINDOW", self._on_close)

    # ---------------- UI ----------------
    def _build(self):
        pad = {"padx": 6, "pady": 3}
        gray = {"foreground": "#666"}

        kf = ttk.LabelFrame(self, text="节点类型（SRS / SRT 是两套独立的节点池，一台新机装一种即可；ToDesk 是加装在已有节点上的）")
        kf.pack(fill="x", padx=10, pady=(10, 4))
        self.v_kind = tk.StringVar(value="srs")
        k1 = ttk.Frame(kf)
        k1.pack(fill="x")
        k2 = ttk.Frame(kf)
        k2.pack(fill="x")
        ttk.Radiobutton(k1, text="SRS 节点（RTMP / WebRTC 老链路，源码编译约 10~15 分钟）", variable=self.v_kind,
                        value="srs", command=self._on_kind).pack(side="left", **pad)
        ttk.Radiobutton(k1, text=f"SRT直推节点（MediaMTX {MTX_VERSION}，约 1~3 分钟）", variable=self.v_kind,
                        value="srt", command=self._on_kind).pack(side="left", **pad)
        ttk.Radiobutton(k2, text="ToDesk 节点（PC 远程控制的打洞 / 中转，coturn，约 1~2 分钟）", variable=self.v_kind,
                        value="todesk", command=self._on_kind).pack(side="left", **pad)
        ttk.Label(k2, text="可以和 SRS / SRT 装在同一台，端口不重叠，不会重启它们", **gray).pack(side="left", **pad)

        # ---- 三种共用：新机 + 主服务器 ----
        frm = ttk.LabelFrame(self, text="新机（Ubuntu 22.04 / 24.04，以 root 登录）与主服务器")
        frm.pack(fill="x", padx=10, pady=4)
        self.v_host = tk.StringVar()
        self.v_port = tk.StringVar(value="22")
        self.v_pw = tk.StringVar()
        self.v_pubip = tk.StringVar()
        self.v_main = tk.StringVar(value=DEFAULT_MAIN)
        self.v_main_pw = tk.StringVar()

        r = 0
        ttk.Label(frm, text="新机 IP").grid(row=r, column=0, sticky="e", **pad)
        ttk.Entry(frm, textvariable=self.v_host, width=22).grid(row=r, column=1, sticky="w", **pad)
        ttk.Label(frm, text="SSH 端口").grid(row=r, column=2, sticky="e", **pad)
        ttk.Entry(frm, textvariable=self.v_port, width=8).grid(row=r, column=3, sticky="w", **pad)
        ttk.Label(frm, text="新机 root 密码").grid(row=r, column=4, sticky="e", **pad)
        ttk.Entry(frm, textvariable=self.v_pw, width=30, show="*").grid(row=r, column=5, sticky="w", **pad)

        r += 1
        ttk.Label(frm, text="公网 IP(可空=自动)").grid(row=r, column=0, sticky="e", **pad)
        ttk.Entry(frm, textvariable=self.v_pubip, width=22).grid(row=r, column=1, sticky="w", **pad)
        ttk.Label(frm, text="主服务器 IP").grid(row=r, column=2, sticky="e", **pad)
        ttk.Entry(frm, textvariable=self.v_main, width=16).grid(row=r, column=3, sticky="w", **pad)
        self.lbl_main_pw = ttk.Label(frm, text="主服务器 root 密码")
        self.lbl_main_pw.grid(row=r, column=4, sticky="e", **pad)
        ttk.Entry(frm, textvariable=self.v_main_pw, width=30, show="*").grid(row=r, column=5, sticky="w", **pad)

        r += 1
        self.v_lv1 = tk.BooleanVar(value=True)
        self.v_lv2 = tk.BooleanVar(value=False)
        self.v_lv4 = tk.BooleanVar(value=False)
        self.lbl_lv = ttk.Label(frm, text="节点级别")          # ToDesk 节点不分级别，选 ToDesk 时这一行收起来
        self.lbl_lv.grid(row=r, column=0, sticky="e", **pad)
        lvf = ttk.Frame(frm)
        lvf.grid(row=r, column=1, columnspan=5, sticky="w", **pad)
        self.lvf = lvf
        ttk.Checkbutton(lvf, text="会员级别1（1920×1440 以下）", variable=self.v_lv1).pack(side="left")
        ttk.Checkbutton(lvf, text="会员级别2（原画质 / SRT码账号）", variable=self.v_lv2).pack(side="left", padx=(12, 0))
        ttk.Checkbutton(lvf, text="非会员（含日试用）", variable=self.v_lv4).pack(side="left", padx=(12, 0))
        ttk.Label(lvf, text="可多选；只在新登记节点时写入，已登记的到总后台改", **gray).pack(side="left", padx=(12, 0))

        r += 1
        self.lbl_main_hint = ttk.Label(frm, text="", **gray)
        self.lbl_main_hint.grid(row=r, column=0, columnspan=6, sticky="w", **pad)

        # ---- SRS 专属 ----
        self.f_srs = ttk.LabelFrame(self, text="SRS 节点参数")
        self.v_old = tk.StringVar(value="110.42.9.179")
        self.v_srs_pw = tk.StringVar()
        self.v_remark = tk.StringVar(value="新SRS节点")
        self.v_prio = tk.StringVar(value="200")
        self.v_max = tk.StringVar(value="40")
        r = 0
        ttk.Label(self.f_srs, text="源节点 IP").grid(row=r, column=0, sticky="e", **pad)
        ttk.Entry(self.f_srs, textvariable=self.v_old, width=22).grid(row=r, column=1, sticky="w", **pad)
        ttk.Label(self.f_srs, text="源节点 root 密码").grid(row=r, column=2, columnspan=3, sticky="e", **pad)
        ttk.Entry(self.f_srs, textvariable=self.v_srs_pw, width=30, show="*").grid(row=r, column=5, sticky="w", **pad)
        r += 1
        ttk.Label(self.f_srs, text="节点备注").grid(row=r, column=0, sticky="e", **pad)
        ttk.Entry(self.f_srs, textvariable=self.v_remark, width=22).grid(row=r, column=1, sticky="w", **pad)
        ttk.Label(self.f_srs, text="优先级").grid(row=r, column=2, sticky="e", **pad)
        ttk.Entry(self.f_srs, textvariable=self.v_prio, width=8).grid(row=r, column=3, sticky="w", **pad)
        ttk.Label(self.f_srs, text="最大连接数").grid(row=r, column=4, sticky="e", **pad)
        ttk.Entry(self.f_srs, textvariable=self.v_max, width=8).grid(row=r, column=5, sticky="w", **pad)
        r += 1
        ttk.Label(self.f_srs, text="优先级越小越优先，老节点 100；备注会写进主服务器节点表（stream_ip_config）",
                  **gray).grid(row=r, column=0, columnspan=6, sticky="w", **pad)

        # ---- SRT 专属 ----
        self.f_srt = ttk.LabelFrame(self, text=f"SRT直推节点参数（MediaMTX {MTX_VERSION}，默认开 UDP 8890 + WebRTC）")
        self.v_srt_name = tk.StringVar()
        self.v_srt_prio = tk.StringVar(value="100")
        self.v_srt_max = tk.StringVar(value="0")
        self.v_srt_bw = tk.StringVar(value="0")
        self.v_srt_remark = tk.StringVar()
        self.v_srt_webrtc = tk.BooleanVar(value=True)   # §147 PC 默认 WebRTC(WHEP) 拉流，新节点都要开
        self.v_srt_force = tk.BooleanVar(value=False)
        r = 0
        ttk.Label(self.f_srt, text="节点名称(可空)").grid(row=r, column=0, sticky="e", **pad)
        ttk.Entry(self.f_srt, textvariable=self.v_srt_name, width=22).grid(row=r, column=1, sticky="w", **pad)
        ttk.Label(self.f_srt, text="优先级").grid(row=r, column=2, sticky="e", **pad)
        ttk.Entry(self.f_srt, textvariable=self.v_srt_prio, width=8).grid(row=r, column=3, sticky="w", **pad)
        ttk.Label(self.f_srt, text="最大推流数(0=不限)").grid(row=r, column=4, sticky="e", **pad)
        ttk.Entry(self.f_srt, textvariable=self.v_srt_max, width=8).grid(row=r, column=5, sticky="w", **pad)
        r += 1
        ttk.Label(self.f_srt, text="备注(可空)").grid(row=r, column=0, sticky="e", **pad)
        ttk.Entry(self.f_srt, textvariable=self.v_srt_remark, width=22).grid(row=r, column=1, sticky="w", **pad)
        ttk.Label(self.f_srt, text="出口带宽 Mbps").grid(row=r, column=2, sticky="e", **pad)
        ttk.Entry(self.f_srt, textvariable=self.v_srt_bw, width=8).grid(row=r, column=3, sticky="w", **pad)
        r += 1
        ttk.Checkbutton(self.f_srt, text="开 WebRTC（PC 默认用它拉流，低延迟；TCP 8889 + UDP/TCP 8189）",
                        variable=self.v_srt_webrtc).grid(row=r, column=0, columnspan=4, sticky="w", **pad)
        ttk.Checkbutton(self.f_srt, text="本机已有 MediaMTX 也重装",
                        variable=self.v_srt_force).grid(row=r, column=4, columnspan=2, sticky="w", **pad)
        r += 1
        ttk.Label(self.f_srt, justify="left", **gray, text=(
            "名称空 = 「SRT节点-公网IP」；优先级越小越优先（118 测试节点是 100，同分时老节点在前）。"
            "节点登记进主服务器 srt_node 表 → 总后台「SRT管理 → 节点管理」。\n"
            f"把 mediamtx_{MTX_VERSION}_linux_amd64.tar.gz / _arm64.tar.gz 放在本程序旁边，会先传到新机，"
            "免得新机去 GitHub 下载。依赖后端 §137 已部署。")
        ).grid(row=r, column=0, columnspan=6, sticky="w", **pad)

        # ---- ToDesk 专属 ----
        self.f_td = ttk.LabelFrame(self, text=f"ToDesk 节点参数（coturn，TCP + UDP {TURN_PORT}，UDP {TURN_MIN_PORT}-{TURN_MAX_PORT}）")
        self.v_td_secret = tk.StringVar()
        self.v_td_mbps = tk.StringVar(value="12")
        self.v_td_tick = tk.BooleanVar(value=True)
        self.v_td_force = tk.BooleanVar(value=False)
        r = 0
        ttk.Label(self.f_td, text="中转密钥(可空)").grid(row=r, column=0, sticky="e", **pad)
        ttk.Entry(self.f_td, textvariable=self.v_td_secret, width=44, show="*").grid(row=r, column=1, sticky="w", **pad)
        ttk.Label(self.f_td, text="每条中转限速 Mbps(0=不限)").grid(row=r, column=2, sticky="e", **pad)
        ttk.Entry(self.f_td, textvariable=self.v_td_mbps, width=8).grid(row=r, column=3, sticky="w", **pad)
        r += 1
        ttk.Checkbutton(self.f_td, text="装完并且从这台电脑（节点外面）验证全过后，自动把它勾上「ToDesk」（要填主服务器 root 密码）",
                        variable=self.v_td_tick).grid(row=r, column=0, columnspan=4, sticky="w", **pad)
        r += 1
        ttk.Checkbutton(self.f_td, text="本机已有别的 coturn 配置也覆盖（旧配置自动备份）",
                        variable=self.v_td_force).grid(row=r, column=0, columnspan=4, sticky="w", **pad)
        r += 1
        ttk.Label(self.f_td, justify="left", **gray, text=(
            "中转密钥 = 总后台「SRS节点管理」页面最下面「ToDesk 节点」卡片里那一串；空着 = 用主服务器密码自己去读。\n"
            "勾上 ToDesk 立刻生效：之后每次远程控制连接都会把这台下发给 PC（两台电脑仍然优先直连，直连不通才走它）。"
            "节点要先在 SRS / SRT 节点表里登记过才勾得上。\n"
            "带宽和推流共用：走中转时画面流量一进一出都过这台。重新部署会重启 coturn，正在走中转的远程控制会断一下。")
        ).grid(row=r, column=0, columnspan=4, sticky="w", **pad)

        self.bar = ttk.Frame(self)
        self.bar.pack(fill="x", padx=10, pady=4)
        self.btn_go = ttk.Button(self.bar, text="一键部署", command=lambda: self._start("install"))
        self.btn_go.pack(side="left", padx=(0, 6))
        self.btn_verify = ttk.Button(self.bar, text="仅核对(verify)", command=lambda: self._start("verify"))
        self.btn_verify.pack(side="left")
        self.v_status = tk.StringVar(value="就绪")
        ttk.Label(self.bar, textvariable=self.v_status).pack(side="right")

        self.txt = ScrolledText(self, wrap="word", font=("Consolas", 10), state="disabled",
                                background="#111", foreground="#ddd", insertbackground="#ddd")
        self.txt.pack(fill="both", expand=True, padx=10, pady=(0, 10))
        for tag, color in (("ok", "#5fd75f"), ("bad", "#ff5f5f"), ("warn", "#ffd75f"), ("sys", "#7fbfff")):
            self.txt.tag_config(tag, foreground=color)

    def _on_kind(self):
        kind = self.v_kind.get()
        if kind == "todesk":
            self.lbl_lv.grid_remove()
            self.lvf.grid_remove()
        else:
            self.lbl_lv.grid()
            self.lvf.grid()
        self.f_td.pack_forget()
        if kind == "todesk":
            self.f_srs.pack_forget()
            self.f_srt.pack_forget()
            self.f_td.pack(fill="x", padx=10, pady=4, before=self.bar)
            self.lbl_main_pw.configure(text="主服务器 root 密码（可空）")
            self.lbl_main_hint.configure(text="主服务器密码用于：读中转密钥（下面没填密钥时）、装完把这台勾上「ToDesk」。"
                                              "两样都不用就不用填。密钥和密码都不写进日志。")
            self.btn_go.configure(text="一键部署 ToDesk 节点")
        elif kind == "srt":
            self.f_srs.pack_forget()
            self.f_srt.pack(fill="x", padx=10, pady=4, before=self.bar)
            self.lbl_main_pw.configure(text="主服务器 root 密码（必填）")
            self.lbl_main_hint.configure(text="主服务器密码用于：把节点登记进 srt_node 表、读回流量上报、"
                                              "借主服务器从外网探测本机 UDP 8890。新机 root 密码只用于本次 SSH。")
            self.btn_go.configure(text="一键部署 SRT 节点")
        else:
            self.f_srt.pack_forget()
            self.f_srs.pack(fill="x", padx=10, pady=4, before=self.bar)
            self.lbl_main_pw.configure(text="主服务器 root 密码（可空）")
            self.lbl_main_hint.configure(text="主服务器密码空 = 与源节点相同。源节点 = 拉 SRS 源码/配置的老节点；"
                                              "主服务器用于登记节点表和回调白名单。")
            self.btn_go.configure(text="一键部署 SRS 节点")

    # ---------------- 配置记忆（不存密码） ----------------
    def _load_conf(self):
        try:
            with open(CONF_PATH, "r", encoding="utf-8") as f:
                c = json.load(f)
        except Exception:
            return
        for k, attr in CONF_VARS:
            v = c.get(k)
            if v not in (None, ""):
                getattr(self, attr).set(str(v))
        if self.v_kind.get() not in SCRIPTS:
            self.v_kind.set("srs")
        self.v_td_tick.set(bool(c.get("td_tick", True)))
        self.v_srt_webrtc.set(bool(c.get("srt_webrtc", True)))   # §147 没存过 = 默认开
        self.v_lv1.set(bool(c.get("lv1", True)))
        self.v_lv2.set(bool(c.get("lv2", False)))
        self.v_lv4.set(bool(c.get("lv4", False)))

    def _save_conf(self):
        c = {k: getattr(self, attr).get() for k, attr in CONF_VARS}
        c["srt_webrtc"] = bool(self.v_srt_webrtc.get())
        c["td_tick"] = bool(self.v_td_tick.get())
        c["lv1"] = bool(self.v_lv1.get())
        c["lv2"] = bool(self.v_lv2.get())
        c["lv4"] = bool(self.v_lv4.get())
        try:
            with open(CONF_PATH, "w", encoding="utf-8") as f:
                json.dump(c, f, ensure_ascii=False, indent=1)
        except Exception:
            pass

    # ---------------- 日志 ----------------
    def log(self, line: str, tag: str | None = None):
        line = ANSI_RE.sub("", line).rstrip("\r\n")
        for s in self._scrub:
            line = line.replace(s, "***")
        if tag is None:
            if "✅" in line or "[INFO] 全部通过" in line:
                tag = "ok"
            elif "❌" in line or "[FAIL]" in line:
                tag = "bad"
            elif "[WARN]" in line:
                tag = "warn"
        if self.log_fp:
            try:
                self.log_fp.write(line + "\n")
                self.log_fp.flush()
            except Exception:
                pass

        def _append():
            self.txt.configure(state="normal")
            self.txt.insert("end", line + "\n", tag or ())
            self.txt.see("end")
            self.txt.configure(state="disabled")

        self.after(0, _append)

    def _set_status(self, s: str):
        self.after(0, lambda: self.v_status.set(s))

    # ---------------- 脚本环境变量（主线程里取控件值） ----------------
    def _node_level(self) -> int:
        """节点级别掩码（和后端 NodeLevel 一致）：1 = 会员级别1，2 = 会员级别2，4 = 非会员，可相加；0 = 一个都没选"""
        return (1 if self.v_lv1.get() else 0) | (2 if self.v_lv2.get() else 0) | (4 if self.v_lv4.get() else 0)

    def _srs_env(self) -> list[str]:
        env = [
            f"export SRS_PW=\"$(cat {REMOTE_PW})\"",
            f"export SRC_PW=\"$(cat {REMOTE_PW})\"",
            f"export MAIN_PW=\"$(cat {REMOTE_MAIN_PW})\"",
            f"export OLD_NODE={shlex.quote(self.v_old.get().strip() or '110.42.9.179')}",
            f"export MAIN_SRV={shlex.quote(self.v_main.get().strip() or '116.62.108.92')}",
            f"export PRIORITY={shlex.quote(self.v_prio.get().strip() or '200')}",
            f"export MAX_CONN={shlex.quote(self.v_max.get().strip() or '40')}",
            f"export NODE_LEVEL={self._node_level()}",
            f"export REMARK={shlex.quote(self.v_remark.get().strip() or '新SRS节点')}",
        ]
        pub = self.v_pubip.get().strip()
        if pub:
            env.append(f"export PUBLIC_IP={shlex.quote(pub)}")
        return env

    def _srt_env(self, mode: str) -> list[str]:
        def g(v):
            return v.get().strip()
        env = [
            f"export MAIN_PW=\"$(cat {REMOTE_MAIN_PW})\"",
            f"export MAIN_SRV={shlex.quote(g(self.v_main) or '116.62.108.92')}",
            f"export MTX_VERSION={shlex.quote(MTX_VERSION)}",
            f"export PRIORITY={shlex.quote(g(self.v_srt_prio) or '100')}",
            f"export MAX_STREAMS={shlex.quote(g(self.v_srt_max) or '0')}",
            f"export BANDWIDTH_MBPS={shlex.quote(g(self.v_srt_bw) or '0')}",
            f"export NODE_LEVEL={self._node_level()}",
            f"export WEBRTC={'1' if self.v_srt_webrtc.get() else '0'}",
        ]
        for key, var in (("NODE_NAME", self.v_srt_name), ("REMARK", self.v_srt_remark), ("PUBLIC_IP", self.v_pubip)):
            if g(var):
                env.append(f"export {key}={shlex.quote(g(var))}")
        if mode == "install" and self.v_srt_force.get():
            env.append("export FORCE_REINSTALL=1")
        return env

    def _td_env(self, mode: str) -> list[str]:
        """中转密钥那一行不在这里：密钥可能要到工作线程里才从主服务器读到，读到后再加（见 _worker）"""
        env = [f"export MAX_MBPS={shlex.quote(self.v_td_mbps.get().strip() or '12')}"]
        pub = self.v_pubip.get().strip()
        if pub:
            env.append(f"export PUBLIC_IP={shlex.quote(pub)}")
        if mode == "install" and self.v_td_force.get():
            env.append("export FORCE_REINSTALL=1")
        return env

    # ---------------- 主流程 ----------------
    def _start(self, mode: str):
        if self.running:
            return
        kind = self.v_kind.get()
        host = self.v_host.get().strip()
        pw = self.v_pw.get()
        if not host or not pw:
            messagebox.showwarning(APP_TITLE, "请填写新机 IP 和 root 密码")
            return
        try:
            port = int(self.v_port.get().strip() or "22")
        except ValueError:
            messagebox.showwarning(APP_TITLE, "SSH 端口必须是数字")
            return
        if kind != "todesk" and not self._node_level():
            messagebox.showwarning(APP_TITLE, "节点级别至少勾一个（会员级别1 / 会员级别2 / 非会员，可以多勾）")
            return

        if kind == "todesk":
            main = self.v_main.get().strip() or DEFAULT_MAIN
            main_pw = self.v_main_pw.get()
            secret = self.v_td_secret.get().strip()
            pub = self.v_pubip.get().strip() or host
            tick = mode == "install" and self.v_td_tick.get()
            if not HOST_RE.fullmatch(host) or not HOST_RE.fullmatch(pub):
                messagebox.showwarning(APP_TITLE, "新机 IP / 公网 IP 里有意外的字符")
                return
            if host == main:
                messagebox.showwarning(APP_TITLE, "新机 IP 不能是主服务器")
                return
            if secret and not TURN_SECRET_RE.fullmatch(secret):
                messagebox.showwarning(APP_TITLE, "中转密钥不对：应该是总后台「ToDesk 节点」卡片里那一长串，原样复制")
                return
            if mode == "install" and not secret and not main_pw:
                messagebox.showwarning(APP_TITLE, "请填中转密钥，或者填主服务器 root 密码（本程序自己去读密钥）")
                return
            if tick and not main_pw:
                messagebox.showwarning(APP_TITLE, "勾了「自动勾上 ToDesk」就要填主服务器 root 密码；\n"
                                                  "不想填就把那个勾去掉，装完自己到总后台勾。")
                return
            if not UINT_RE.fullmatch(self.v_td_mbps.get().strip() or "12"):
                messagebox.showwarning(APP_TITLE, "每条中转限速 必须是非负整数")
                return
            if mode == "install" and not messagebox.askyesno(
                    APP_TITLE, f"要在 {host} 上装 / 重装 coturn：\n\n"
                               "· 不会动这台上的 SRS / MediaMTX / nginx；\n"
                               "· 如果这台已经是 ToDesk 节点，coturn 会重启，正在走中转的远程控制会断一下；\n"
                               + ("· 装完并从这台电脑验证全过后，会把它勾上「ToDesk」，立刻对 PC 生效。\n"
                                  if tick else "· 不会自动勾「ToDesk」，装完要自己到总后台勾才会下发给 PC。\n")
                               + "\n确定继续？"):
                return
            job = {"kind": "todesk", "secrets": {}, "env": self._td_env(mode),
                   "td": {"secret": secret, "main": main, "main_pw": main_pw, "pub": pub, "tick": tick}}
        elif kind == "srs":
            srs_pw = self.v_srs_pw.get()
            main_pw = self.v_main_pw.get() or srs_pw
            if not srs_pw:
                messagebox.showwarning(APP_TITLE, "请填写源节点的 root 密码（脚本要去源节点拉源码）")
                return
            try:
                int(self.v_prio.get().strip() or "200")
                int(self.v_max.get().strip() or "40")
            except ValueError:
                messagebox.showwarning(APP_TITLE, "优先级 / 最大连接数 必须是数字")
                return
            job = {"kind": "srs", "secrets": {REMOTE_PW: srs_pw, REMOTE_MAIN_PW: main_pw},
                   "env": self._srs_env()}
        else:
            main_pw = self.v_main_pw.get()
            if not main_pw:
                messagebox.showwarning(APP_TITLE, "请填写主服务器 root 密码（SRT 节点要登记进主服务器 srt_node 表，"
                                                  "并借主服务器从外网探测 UDP 8890）")
                return
            for label, var in (("优先级", self.v_srt_prio), ("最大推流数", self.v_srt_max), ("出口带宽", self.v_srt_bw)):
                if not UINT_RE.fullmatch(var.get().strip() or "0"):
                    messagebox.showwarning(APP_TITLE, f"{label} 必须是非负整数")
                    return
            if host == (self.v_main.get().strip() or "116.62.108.92"):
                messagebox.showwarning(APP_TITLE, "新机 IP 不能是主服务器")
                return
            if mode == "install" and self.v_srt_force.get() and not messagebox.askyesno(
                    APP_TITLE, "已勾选「本机已有 MediaMTX 也重装」：会停掉新机上现有的 mediamtx，用新配置覆盖"
                               "（旧配置自动备份）。\n\n118 这类老节点应该用 apply-srtdirect-auth.sh 切换，不要重装。确定继续？"):
                return
            job = {"kind": "srt", "secrets": {REMOTE_MAIN_PW: main_pw}, "env": self._srt_env(mode)}

        self._save_conf()
        self.running = True
        self.btn_go.configure(state="disabled")
        self.btn_verify.configure(state="disabled")
        self.txt.configure(state="normal")
        self.txt.delete("1.0", "end")
        self.txt.configure(state="disabled")
        ts = _dt.datetime.now().strftime("%Y%m%d-%H%M%S")
        log_path = os.path.join(app_dir(), f"{kind}-deploy-{host}-{ts}.log")
        try:
            self.log_fp = open(log_path, "w", encoding="utf-8")
        except Exception:
            self.log_fp = None
        self.log(f"[本地] 日志文件: {log_path}", "sys")
        threading.Thread(target=self._worker, args=(mode, host, port, pw, job), daemon=True).start()

    @staticmethod
    def _run_quick(cli: paramiko.SSHClient, cmd: str, timeout: int = 20) -> str:
        _, out, _ = cli.exec_command(cmd, timeout=timeout)
        return out.read().decode("utf-8", "replace")

    def _upload_tarball(self, cli: paramiko.SSHClient, sftp: paramiko.SFTPClient):
        """按新机架构把 exe 旁边的 MediaMTX tarball 传到 /root/（脚本优先用它，并做 sha256 校验）"""
        raw = self._run_quick(cli, "uname -m").strip()
        arch = MTX_ARCH.get(raw)
        if not arch:
            self.log(f"[本地] 新机架构 {raw or '未知'} 不在 {sorted(set(MTX_ARCH.values()))} 里，交给脚本判断", "warn")
            return
        name = f"mediamtx_{MTX_VERSION}_linux_{arch}.tar.gz"
        local = find_tarball(arch)
        if not local:
            self.log(f"[本地] 本程序旁边没有 {name}，脚本会从 GitHub 下载（新机连不上 GitHub 会失败，"
                     "可把 tarball 放到 exe 旁边再部署）", "warn")
            return
        remote = f"/root/{name}"
        size = os.path.getsize(local)
        try:
            if sftp.stat(remote).st_size == size:
                self.log(f"[本地] 新机已有 {remote}（大小一致），不重复上传；脚本会校验 sha256", "sys")
                return
        except IOError:
            pass
        self.log(f"[本地] 新机架构 {raw} → 上传 {name}（{size / 1048576:.1f} MB）…", "sys")
        self._set_status(f"上传 {name} …")
        step = [0]

        def progress(done, total):
            pct = int(done * 100 / total) if total else 100
            if pct >= step[0] + 20 or done == total:
                step[0] = pct
                self.log(f"[本地]   上传 {pct}%", "sys")

        sftp.put(local, remote + ".part", callback=progress)
        try:
            sftp.posix_rename(remote + ".part", remote)
        except IOError:
            try:
                sftp.remove(remote)
            except IOError:
                pass
            sftp.rename(remote + ".part", remote)

    def _worker(self, mode, host, port, pw, job):
        rc = -1
        cli = None
        kind = job["kind"]
        try:
            if kind == "todesk":
                td = job["td"]
                if not td["secret"] and td["main_pw"]:
                    self._set_status("读中转密钥…")
                    self.log(f"[本地] 没填中转密钥，从主服务器 {td['main']} 读（不显示）…", "sys")
                    td["secret"] = fetch_turn_secret(td["main"], td["main_pw"])
                    self.log("[本地] 中转密钥已读到", "sys")
                if td["secret"]:
                    self._scrub = [td["secret"]]
                    job["secrets"][REMOTE_TURN_SECRET] = td["secret"]
                    job["env"].insert(0, f"export TURN_SECRET=\"$(cat {REMOTE_TURN_SECRET})\"")
                # 没有密钥只可能是「仅核对」：脚本自己从节点上的配置里读
            self._set_status("连接中…")
            self.log(f"[本地] 连接 root@{host}:{port} …", "sys")
            cli = paramiko.SSHClient()
            cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
            cli.connect(host, port=port, username="root", password=pw, timeout=20,
                        banner_timeout=30, auth_timeout=30, allow_agent=False, look_for_keys=False)
            cli.get_transport().set_keepalive(30)
            self.log("[本地] SSH 已连接", "sys")

            script_name = SCRIPTS[kind]
            remote_script = "/root/" + script_name
            script, src = load_script_bytes(script_name)
            self.log(f"[本地] 脚本来源: {src}（{len(script)} 字节，已转 LF）", "sys")

            runner = build_runner(job["env"], remote_script, mode)

            sftp = cli.open_sftp()
            if kind == "srt" and mode == "install":
                self._upload_tarball(cli, sftp)
            with sftp.file(remote_script, "wb") as f:
                f.write(script)
            sftp.chmod(remote_script, 0o700)
            for path, secret in job["secrets"].items():
                with sftp.file(path, "wb"):
                    pass
                sftp.chmod(path, 0o600)  # 先收紧权限再写内容
                with sftp.file(path, "wb") as f:
                    f.write(secret.encode("utf-8"))
            with sftp.file(REMOTE_RUNNER, "wb") as f:
                f.write(runner.encode("utf-8"))
            sftp.chmod(REMOTE_RUNNER, 0o700)
            sftp.close()
            if kind == "srs":
                self.log(f"[本地] 已上传 {remote_script}，开始执行（mode={mode}）。首次编译约 10~15 分钟，请勿关闭窗口。", "sys")
                self._set_status("执行中…（编译阶段日志会停顿几分钟，正常）")
            elif kind == "todesk":
                self.log(f"[本地] 已上传 {remote_script}，开始执行（mode={mode}）。约 1~2 分钟（自检要半分钟），请勿关闭窗口。", "sys")
                self._set_status("执行中…")
            else:
                self.log(f"[本地] 已上传 {remote_script}，开始执行（mode={mode}）。约 1~3 分钟，请勿关闭窗口。", "sys")
                self._set_status("执行中…")

            # 用 pty：stderr 合流、行缓冲；LANG 保证中文不被 bash 转义
            chan = cli.get_transport().open_session()
            chan.get_pty(width=200)
            chan.settimeout(60)
            chan.exec_command(f"LANG=C.UTF-8 bash {REMOTE_RUNNER}")
            buf = b""
            while True:
                try:
                    data = chan.recv(4096)
                except socket.timeout:
                    if chan.exit_status_ready():
                        break
                    continue
                if not data:
                    break
                buf += data
                while b"\n" in buf:
                    line, buf = buf.split(b"\n", 1)
                    self.log(line.decode("utf-8", "replace"))
            if buf:
                self.log(buf.decode("utf-8", "replace"))
            rc = chan.recv_exit_status()
            chan.close()
            if kind == "todesk" and rc == 0:
                self.log("[本地] 节点上的脚本返回 0（节点本机自检全过）", "ok")
                rc = self._todesk_after(mode, job["td"])
        except paramiko.AuthenticationException:
            self.log("[本地] ❌ SSH 认证失败：新机 root 密码不对，或该机禁止 root 密码登录", "bad")
        except Exception as e:  # noqa: BLE001
            self.log(f"[本地] ❌ 出错: {type(e).__name__}: {e}", "bad")
        finally:
            try:
                if cli:
                    cli.close()
            except Exception:
                pass
            if rc == 0:
                self.log("[本地] ✅ 全部完成" if kind == "todesk" else "[本地] ✅ 脚本执行完毕，返回 0", "ok")
                self._set_status("完成")
            elif rc == TD_RC_OUTSIDE:
                self.log("[本地] ❌ 节点上装好了、本机自检也过了，但从这台电脑（节点外面）验证没过，所以没有勾 ToDesk。"
                         f"多半是云控制台的安全组 / 防火墙：放行 TCP {TURN_PORT}、UDP {TURN_PORT}、"
                         f"UDP {TURN_MIN_PORT}-{TURN_MAX_PORT} 后点「仅核对」，过了再点一次「一键部署」或到总后台自己勾。", "bad")
                self._set_status("失败（外面验证没过）")
            elif rc == TD_RC_TICK:
                self.log("[本地] ❌ 节点装好了、外面验证也过了，但没能勾上 ToDesk（原因见上）。"
                         "解决后可以到总后台「SRS节点管理」或「SRT管理 → 节点管理」自己勾。", "bad")
                self._set_status("节点已装好，ToDesk 没勾上")
            else:
                if kind == "srs":
                    hint = "若只是外网端口不通：去云控制台放行 TCP 1935/1985/7001、UDP 7999/10080 后点「仅核对」"
                elif kind == "todesk":
                    hint = ("看上面 ❌ 的那几条；脚本可以重复跑。提示「本机 coturn 已经有别的配置」→ 确认可以覆盖后勾上"
                            "「本机已有别的 coturn 配置也覆盖」再部署。没有勾 ToDesk。")
                else:
                    hint = ("外网端口不通 → 去云控制台安全组/防火墙放行 UDP 8890（开了 WebRTC 再放行 TCP 8889、"
                            "UDP/TCP 8189）后点「仅核对」；提示没有 srt_node 表 / 表是空的 → 先部署后端并打开一次"
                            "「SRT管理 → 节点管理」，再点「仅核对」")
                self.log(f"[本地] ❌ 脚本返回 {rc}。{hint}", "bad")
                self._set_status(f"失败（返回 {rc}）")
            self._scrub = []
            if self.log_fp:
                try:
                    self.log_fp.close()
                except Exception:
                    pass
                self.log_fp = None
            self.running = False
            self.after(0, lambda: (self.btn_go.configure(state="normal"), self.btn_verify.configure(state="normal")))

    def _todesk_after(self, mode: str, td: dict) -> int:
        """节点上的脚本过了以后：从这台电脑（节点外面）再验证一遍，全过才勾 ToDesk。
        返回 0 / TD_RC_OUTSIDE（外面验证没过）/ TD_RC_TICK（要勾但没勾上）。自己吃掉异常，不往外抛。"""
        def say(passed, text):
            if passed is None:
                self.log(f"[本地] {text}", "warn")
            else:
                self.log(f"[本地] {'✅' if passed else '❌'} {text}")

        self._set_status("从本机验证…")
        self.log(f"[本地] —— 从这台电脑（节点外面）验证 {td['pub']} ——", "sys")
        try:
            bad = todesk_outside_check(td["pub"], td["secret"] or None, say)
        except Exception as e:  # noqa: BLE001
            say(False, f"外面验证出错：{type(e).__name__}: {e}")
            bad = 1
        if bad:
            return TD_RC_OUTSIDE
        if mode == "install" and td["tick"]:
            if not td["secret"]:      # 不会走到（install 一定有密钥），留着防止以后改流程时漏掉
                say(False, "没有中转密钥，账号相关的没验证过，不勾 ToDesk")
                return TD_RC_TICK
            self._set_status("勾 ToDesk…")
            self.log(f"[本地] —— 外面验证全过，到主服务器 {td['main']} 把这台勾上 ToDesk ——", "sys")
            try:
                return 0 if todesk_tick(td["main"], td["main_pw"], td["pub"], say) else TD_RC_TICK
            except Exception as e:  # noqa: BLE001
                say(False, f"勾 ToDesk 出错：{e}")
                return TD_RC_TICK
        if td["main_pw"]:             # 不勾的情况下，顺手说一下现在勾没勾（只读）
            try:
                rows = todesk_rows(td["main"], td["main_pw"], td["pub"])
                on = [r for r in rows if r["enabled"] and r["todesk"]]
                if on:
                    self.log(f"[本地] 这台现在是勾着 ToDesk 的（{POOL_PAGE[on[0]['pool']]} id {on[0]['id']}），正在下发给 PC", "sys")
                elif rows:
                    self.log("[本地] 这台现在没勾 ToDesk，不会下发给 PC；要用就到总后台勾上", "warn")
                else:
                    self.log("[本地] 这台不在 SRS / SRT 节点表里，勾不了 ToDesk", "warn")
            except Exception as e:  # noqa: BLE001
                self.log(f"[本地] 查这台勾没勾 ToDesk 时出错（不影响上面的结果）：{e}", "warn")
        elif mode == "install":
            self.log("[本地] 没有自动勾 ToDesk：到总后台「SRS节点管理」或「SRT管理 → 节点管理」把这台勾上，才会下发给 PC", "warn")
        return 0

    def _on_close(self):
        if self.running and not messagebox.askyesno(APP_TITLE, "部署正在进行，关闭窗口会中断 SSH（服务器上的脚本也会随之被杀）。确定关闭？"):
            return
        self.destroy()


if __name__ == "__main__":
    App().mainloop()
