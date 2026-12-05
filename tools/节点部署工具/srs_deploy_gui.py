# -*- coding: utf-8 -*-
"""
金凤凰 流媒体节点一键部署 · 图形界面（SRS / SRT直推）

只做一件事：把同目录（或打包内置）的部署脚本传到新机，以 root 跑起来，把日志实时显示出来。
  - SRS 节点    → srs-node-install.sh（源码编译 SRS，登记 stream_ip_config）
  - SRT直推节点 → srt-node-install.sh（MediaMTX，登记 srt_node）；exe 旁边有
                  mediamtx_<版本>_linux_<amd64|arm64>.tar.gz 时先传到新机 /root/，新机就不用去 GitHub 下载
所有部署逻辑都在脚本里，本程序不改任何服务器配置；密码只写进新机 /root 下 0600 临时文件，跑完（或断开）即删。

打包：见同目录 build.bat
"""
import datetime as _dt
import json
import os
import re
import shlex
import socket
import sys
import threading
import tkinter as tk
from tkinter import messagebox, ttk
from tkinter.scrolledtext import ScrolledText

import paramiko

APP_TITLE = "流媒体节点一键部署（SRS / SRT）"
SRS_SCRIPT = "srs-node-install.sh"
SRT_SCRIPT = "srt-node-install.sh"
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
    cleanup = f"rm -f {REMOTE_PW} {REMOTE_MAIN_PW} {REMOTE_RUNNER}"
    return ("#!/bin/bash\n"
            f"trap '{cleanup}' EXIT\n"
            "trap 'exit 129' HUP INT TERM\n"  # SSH 断开 / 关窗口时也走 EXIT 删密码文件
            "cd /root\n" + "\n".join(env_lines) +
            f"\nbash {remote_script} {arg}\nexit $?\n")


CONF_PATH = os.path.join(app_dir(), "srs-deploy-tool.json")
# 记住的输入项（不存密码）：json 键 → 控件变量名
CONF_VARS = (("kind", "v_kind"), ("host", "v_host"), ("port", "v_port"), ("main", "v_main"),
             ("old", "v_old"), ("remark", "v_remark"), ("prio", "v_prio"), ("max", "v_max"),
             ("srt_name", "v_srt_name"), ("srt_prio", "v_srt_prio"), ("srt_max", "v_srt_max"),
             ("srt_bw", "v_srt_bw"), ("srt_remark", "v_srt_remark"))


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
        self.geometry("960x740")
        self.minsize(820, 560)
        self.running = False
        self.log_fp = None
        self._build()
        self._load_conf()
        self._on_kind()
        self.protocol("WM_DELETE_WINDOW", self._on_close)

    # ---------------- UI ----------------
    def _build(self):
        pad = {"padx": 6, "pady": 3}
        gray = {"foreground": "#666"}

        kf = ttk.LabelFrame(self, text="节点类型（SRS / SRT 是两套独立的节点池，一台新机装一种即可）")
        kf.pack(fill="x", padx=10, pady=(10, 4))
        self.v_kind = tk.StringVar(value="srs")
        ttk.Radiobutton(kf, text="SRS 节点（RTMP / WebRTC 老链路，源码编译约 10~15 分钟）", variable=self.v_kind,
                        value="srs", command=self._on_kind).pack(side="left", **pad)
        ttk.Radiobutton(kf, text=f"SRT直推节点（MediaMTX {MTX_VERSION}，约 1~3 分钟）", variable=self.v_kind,
                        value="srt", command=self._on_kind).pack(side="left", **pad)

        # ---- 两种共用：新机 + 主服务器 ----
        frm = ttk.LabelFrame(self, text="新机（Ubuntu 22.04 / 24.04，以 root 登录）与主服务器")
        frm.pack(fill="x", padx=10, pady=4)
        self.v_host = tk.StringVar()
        self.v_port = tk.StringVar(value="22")
        self.v_pw = tk.StringVar()
        self.v_pubip = tk.StringVar()
        self.v_main = tk.StringVar(value="116.62.108.92")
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
        ttk.Label(frm, text="节点级别").grid(row=r, column=0, sticky="e", **pad)
        lvf = ttk.Frame(frm)
        lvf.grid(row=r, column=1, columnspan=5, sticky="w", **pad)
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
        if self.v_kind.get() == "srt":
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
        if self.v_kind.get() not in ("srs", "srt"):
            self.v_kind.set("srs")
        self.v_srt_webrtc.set(bool(c.get("srt_webrtc", True)))   # §147 没存过 = 默认开
        self.v_lv1.set(bool(c.get("lv1", True)))
        self.v_lv2.set(bool(c.get("lv2", False)))
        self.v_lv4.set(bool(c.get("lv4", False)))

    def _save_conf(self):
        c = {k: getattr(self, attr).get() for k, attr in CONF_VARS}
        c["srt_webrtc"] = bool(self.v_srt_webrtc.get())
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
        if not self._node_level():
            messagebox.showwarning(APP_TITLE, "节点级别至少勾一个（会员级别1 / 会员级别2 / 非会员，可以多勾）")
            return

        if kind == "srs":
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
            self._set_status("连接中…")
            self.log(f"[本地] 连接 root@{host}:{port} …", "sys")
            cli = paramiko.SSHClient()
            cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
            cli.connect(host, port=port, username="root", password=pw, timeout=20,
                        banner_timeout=30, auth_timeout=30, allow_agent=False, look_for_keys=False)
            cli.get_transport().set_keepalive(30)
            self.log("[本地] SSH 已连接", "sys")

            script_name = SRS_SCRIPT if kind == "srs" else SRT_SCRIPT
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
                self.log("[本地] ✅ 脚本执行完毕，返回 0", "ok")
                self._set_status("完成")
            else:
                if kind == "srs":
                    hint = "若只是外网端口不通：去云控制台放行 TCP 1935/1985/7001、UDP 7999/10080 后点「仅核对」"
                else:
                    hint = ("外网端口不通 → 去云控制台安全组/防火墙放行 UDP 8890（开了 WebRTC 再放行 TCP 8889、"
                            "UDP/TCP 8189）后点「仅核对」；提示没有 srt_node 表 / 表是空的 → 先部署后端并打开一次"
                            "「SRT管理 → 节点管理」，再点「仅核对」")
                self.log(f"[本地] ❌ 脚本返回 {rc}。{hint}", "bad")
                self._set_status(f"失败（返回 {rc}）")
            if self.log_fp:
                try:
                    self.log_fp.close()
                except Exception:
                    pass
                self.log_fp = None
            self.running = False
            self.after(0, lambda: (self.btn_go.configure(state="normal"), self.btn_verify.configure(state="normal")))

    def _on_close(self):
        if self.running and not messagebox.askyesno(APP_TITLE, "部署正在进行，关闭窗口会中断 SSH（服务器上的脚本也会随之被杀）。确定关闭？"):
            return
        self.destroy()


if __name__ == "__main__":
    App().mainloop()
