# -*- coding: utf-8 -*-
"""
安卓打包上传：选 App + 填版本号 → 改版本号 → gradle 签名打 release → 校验包名/版本/签名
→ 上传服务器覆盖下载文件（旧包留 xxx_prev.apk）→ 改后端 App 配置（强更块 + 登录最新版本）→ 提交版本号到 git。

配置在 exe（或本脚本）同目录的「打包配置.json」（第一次运行自动生成，可改路径/签名/文件名）。
默认路径：工具在合并仓库里（<根>\\tools\\安卓打包工具）就按仓库相对位置找工程、签名、密码文件，否则用 E 盘原来的位置。
服务器 root 密码不放这里，运行时读 passwordFile（部署脚本用的那份）。
打 exe：pyinstaller --noconfirm --clean 安卓打包上传.spec（只用标准库 + tkinter）。

命令行（调试用）：
  安卓打包上传.exe --selftest        只测服务器连接、上传删除一个小文件、读回配置（不改任何线上内容）
"""
import base64
import datetime
import hashlib
import json
import os
import queue
import re
import shutil
import subprocess
import sys
import tempfile
import threading
import urllib.request

BASE = os.path.dirname(sys.executable if getattr(sys, "frozen", False) else os.path.abspath(__file__))
CONFIG_PATH = os.path.join(BASE, "打包配置.json")


def _first_existing(*paths):
    """返回第一个存在的路径；都不存在就返回第一个（报错时能看到期望的位置）"""
    for p in paths:
        if os.path.exists(p):
            return p
    return paths[0]


def _find_repo_root():
    """工具放在合并仓库里（<根>\\tools\\安卓打包工具[\\dist]）时返回 <根>，否则返回 None"""
    d = BASE
    for _ in range(4):
        if os.path.isdir(os.path.join(d, "android")) and os.path.isdir(os.path.join(d, "tools", "安卓签名")):
            return d
        d = os.path.dirname(d)
    return None


# 默认路径：在合并仓库里就按仓库的相对位置找工程 / 签名 / 密码文件，否则用这台电脑上原来的位置（2026-12 起的 E 盘布局）
ROOT = _find_repo_root()
if ROOT:
    _ANDROID = os.path.join(ROOT, "android")
    _KEYS = os.path.join(ROOT, "tools", "安卓签名")
    _PWFILE = os.path.join(ROOT, "server", "deploy", "deploy_pass.txt")
    _GIT_USER, _GIT_EMAIL = "", ""   # 空 = 用仓库自己配置的 git 身份
    _JFH2 = os.path.join(_ANDROID, "jfh2")
else:
    _ANDROID = r"E:\sb\ios-android"
    _KEYS = r"E:\jfh\tools\安卓签名"
    _PWFILE = r"E:\javafx\Acard\aic\deploy\deploy_pass.txt"
    _GIT_USER, _GIT_EMAIL = "yinyuan1990", "yinyuan1990@users.noreply.github.com"
    _JFH2 = r"E:\szvedio\android\jfh2"   # 金凤凰2 只在合并仓库 szvedio 里，没有单独的仓库

DEFAULT_CONFIG = {
    "server": "116.62.108.92",
    "user": "root",
    # 主服务器 SSH 指纹（和 deploy\_common.ps1 的 $HostKey 一致）：plink / pscp 只认它，不依赖 PuTTY 的指纹缓存；服务器重装后要改；留空 = 不指定
    "hostKey": "SHA256:H6UHbv0W5MPmEv5Lwa+DB/xEPIXrfESAoMudoOmN7k4",
    "passwordFile": _PWFILE,
    "plink": _first_existing(r"E:\yql\tools\plink.exe", r"E:\game\tools\putty\plink.exe", r"C:\Program Files\PuTTY\plink.exe"),
    "pscp": _first_existing(r"E:\yql\tools\pscp.exe", r"E:\game\tools\putty\pscp.exe", r"C:\Program Files\PuTTY\pscp.exe"),
    "remoteSoftDir": "/opt/yql/www/soft",
    "downloadBase": "http://dl.jinfenghuang.vip/updatesoft/",
    "mysqlContainer": "ai-device-mysql",
    "javaHome": r"E:\game\tools\jdk17",
    "androidSdk": r"E:\game\tools\android-sdk",
    "buildTools": r"E:\game\tools\android-sdk\build-tools\35.0.0",
    "gradleUserHome": r"E:\game\tools\gradle-home",   # gradle 的下载缓存放这里，不落 C 盘；留空 = 用系统默认
    "outputDir": os.path.join(BASE, "输出"),
    "gitProxy": "http://127.0.0.1:10808",
    "gitUser": _GIT_USER,
    "gitEmail": _GIT_EMAIL,
    "apps": [
        {"name": "金凤凰", "repo": os.path.join(_ANDROID, "yql-android"), "package": "com.fz.yqlandroid",
         "updateKey": "android", "latestKey": "android", "apk": "jfh.apk",
         "keystore": os.path.join(_KEYS, "jfh", "jfh"), "alias": "jfh", "storePassword": "123456", "keyPassword": "123456"},
        {"name": "健康养生", "repo": os.path.join(_ANDROID, "srtapp"), "package": "com.fz.srtapp",
         "updateKey": "srtapp", "latestKey": "srtapp", "apk": "jkys.apk",
         "keystore": os.path.join(_KEYS, "jkys", "srt"), "alias": "srt", "storePassword": "123456", "keyPassword": "123456"},
        {"name": "OTG", "repo": os.path.join(_ANDROID, "android-otg"), "package": "com.fz.yqlandroid.otg",
         "updateKey": "otg", "latestKey": "otg", "apk": "otg.apk",
         "keystore": os.path.join(_KEYS, "otg", "otg"), "alias": "otg", "storePassword": "123456", "keyPassword": "123456"},
        {"name": "金凤凰cs（jfhcs）", "repo": os.path.join(_ANDROID, "jfhcs"), "package": "com.fz.yqlandroid.cs",
         "updateKey": "jfhcs", "latestKey": "jfhcs", "apk": "jfhcs.apk",
         "keystore": os.path.join(_KEYS, "jfhcs", "jfhcs"), "alias": "jfhcs", "storePassword": "123456", "keyPassword": "123456"},
        # 金凤凰2（2026-12-05 从 jfhcs 复制，包名 .jfh2）。工程在合并仓库 szvedio 里：App 自己带 gitUser / gitEmail（空）
        #   = 提交版本号时不带上面的身份，用 szvedio 仓库自己配置的
        {"name": "金凤凰2（jfh2）", "repo": _JFH2, "package": "com.fz.yqlandroid.jfh2",
         "updateKey": "jfh2", "latestKey": "jfh2", "apk": "jfh2.apk",
         "keystore": os.path.join(_KEYS, "jfh2", "jfh2"), "alias": "jfh2", "storePassword": "123456", "keyPassword": "123456",
         "gitUser": "", "gitEmail": ""},
    ],
}

NO_WINDOW = 0x08000000 if os.name == "nt" else 0


def load_config():
    if not os.path.exists(CONFIG_PATH):
        os.makedirs(BASE, exist_ok=True)
        with open(CONFIG_PATH, "w", encoding="utf-8") as f:
            json.dump(DEFAULT_CONFIG, f, ensure_ascii=False, indent=2)
        return json.loads(json.dumps(DEFAULT_CONFIG))
    with open(CONFIG_PATH, "r", encoding="utf-8") as f:
        cfg = json.load(f)
    for k, v in DEFAULT_CONFIG.items():
        cfg.setdefault(k, v)
    # 工具新加的 App（按 updateKey 认）补进已有的配置文件；已有的条目一个字不动
    have = {a.get("updateKey") for a in cfg["apps"]}
    added = [json.loads(json.dumps(a)) for a in DEFAULT_CONFIG["apps"] if a["updateKey"] not in have]
    if added:
        cfg["apps"].extend(added)
        with open(CONFIG_PATH, "w", encoding="utf-8") as f:
            json.dump(cfg, f, ensure_ascii=False, indent=2)
    return cfg


def version_tuple(v):
    out = []
    for seg in str(v).strip().split("."):
        d = "".join(ch for ch in seg if ch.isdigit())
        out.append(int(d) if d else 0)
    while len(out) > 1 and out[-1] == 0:
        out.pop()
    return tuple(out)


def normalize_version(v):
    v = v.strip()
    if not re.fullmatch(r"\d+(\.\d+){0,2}", v):
        raise ValueError("版本号只能是数字，如 18 或 18.0 或 18.1")
    return v if "." in v else v + ".0"


def decode(b):
    for enc in ("utf-8", "gbk"):
        try:
            return b.decode(enc)
        except UnicodeDecodeError:
            pass
    return b.decode("utf-8", errors="replace")


class Failed(Exception):
    pass


class Server:
    """plink / pscp 封装；密码从 passwordFile 读出写临时 pwfile，用完删。"""

    def __init__(self, cfg, log):
        self.cfg = cfg
        self.log = log
        pw_src = cfg["passwordFile"]
        if not os.path.exists(pw_src):
            raise Failed("找不到服务器密码文件：" + pw_src)
        with open(pw_src, "r", encoding="utf-8-sig") as f:
            pw = f.read().strip()
        fd, self.pwfile = tempfile.mkstemp(prefix="apkrel_", suffix=".pw")
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            f.write(pw)

    def close(self):
        try:
            os.remove(self.pwfile)
        except OSError:
            pass

    @property
    def target(self):
        return "%s@%s" % (self.cfg["user"], self.cfg["server"])

    @property
    def hostkey_args(self):
        hk = (self.cfg.get("hostKey") or "").strip()
        return ["-hostkey", hk] if hk else []

    def run(self, bash, allow_fail=False):
        b64 = base64.b64encode(bash.replace("\r\n", "\n").encode("utf-8")).decode("ascii")
        p = subprocess.run([self.cfg["plink"], "-batch", "-ssh"] + self.hostkey_args + ["-pwfile", self.pwfile, self.target,
                            "echo %s | base64 -d | bash 2>&1" % b64],
                           stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                           creationflags=NO_WINDOW, timeout=600)
        out = decode(p.stdout)
        if p.returncode != 0 and not allow_fail:
            raise Failed("远程命令失败(exit=%d)：%s" % (p.returncode, out.strip()[-800:]))
        return p.returncode, out

    def upload(self, local, remote, progress):
        p = subprocess.Popen([self.cfg["pscp"], "-batch"] + self.hostkey_args + ["-pwfile", self.pwfile, local,
                              "%s:%s" % (self.target, remote)],
                             stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                             creationflags=NO_WINDOW)
        buf = b""
        tail = []
        while True:
            ch = p.stdout.read(256)
            if not ch:
                break
            buf += ch
            parts = re.split(rb"[\r\n]", buf)
            buf = parts[-1]
            for s in parts[:-1]:
                s = decode(s).strip()
                if s:
                    progress(s)
                    tail.append(s)
        p.wait()
        if p.returncode != 0:
            raise Failed("上传失败：" + " / ".join(tail[-3:]))

    def mysql_cmd(self, sql):
        # sql 里只会有 ASCII（值都用 base64 传），放进双引号里给 mysql -e
        c = self.cfg["mysqlContainer"]
        return ('P=$(docker exec %s printenv MYSQL_ROOT_PASSWORD); DB=$(docker exec %s printenv MYSQL_DATABASE); '
                'docker exec %s mysql -uroot -p"$P" "$DB" -N -B -e "%s" 2>&1 | grep -v "Using a password"') % (c, c, c, sql)

    def read_app_configs(self):
        sql = ("SELECT config_key, REPLACE(TO_BASE64(config_value), CHAR(10), '') FROM system_config "
               "WHERE config_key IN ('app.update.config','app.latest.versions')")
        _, out = self.run(self.mysql_cmd(sql))
        res = {}
        for line in out.splitlines():
            parts = line.strip().split("\t")
            if len(parts) == 2 and parts[0] in ("app.update.config", "app.latest.versions"):
                res[parts[0]] = json.loads(base64.b64decode(parts[1]).decode("utf-8")) if parts[1] else {}
        if "app.update.config" not in res:
            raise Failed("读不到线上 app.update.config：" + out.strip()[-500:])
        res.setdefault("app.latest.versions", None)
        return res

    def write_config(self, key, value_obj):
        raw = json.dumps(value_obj, ensure_ascii=False, separators=(",", ":"))
        b64 = base64.b64encode(raw.encode("utf-8")).decode("ascii")
        sql = ("UPDATE system_config SET config_value=CONVERT(FROM_BASE64('%s') USING utf8mb4), updated_at=NOW(6) "
               "WHERE config_key='%s'; SELECT ROW_COUNT();") % (b64, key)
        _, out = self.run(self.mysql_cmd(sql))
        lines = [l.strip() for l in out.splitlines() if l.strip()]
        if not lines or lines[-1] != "1":
            raise Failed("写 %s 失败：%s" % (key, out.strip()[-500:]))


def run_cmd_stream(args, cwd, env, log):
    p = subprocess.Popen(args, cwd=cwd, env=env, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                         stderr=subprocess.STDOUT, creationflags=NO_WINDOW)
    tail = []
    for raw in iter(p.stdout.readline, b""):
        s = decode(raw).rstrip()
        if s:
            log(s, "dim")
            tail.append(s)
            tail = tail[-60:]
    p.wait()
    return p.returncode, tail


def run_capture(args, env=None):
    p = subprocess.run(args, env=env, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                       creationflags=NO_WINDOW)
    return p.returncode, p.stdout


def release(cfg, app, ver_name, ver_code, opts, log, progress):
    """opts: force(强更=本次版本), latest(改登录最新版本), git(提交版本号), upload(False=只打包)"""
    repo = app["repo"]
    gradle_file = os.path.join(repo, "app", "build.gradle.kts")
    for path, what in ((repo, "项目目录"), (gradle_file, "build.gradle.kts"), (app["keystore"], "签名文件"),
                       (os.path.join(cfg["javaHome"], "bin", "java.exe"), "JDK")):
        if not os.path.exists(path):
            raise Failed("找不到%s：%s" % (what, path))

    env = dict(os.environ)
    env["JAVA_HOME"] = cfg["javaHome"]
    env["PATH"] = os.path.join(cfg["javaHome"], "bin") + os.pathsep + env.get("PATH", "")
    sdk = (cfg.get("androidSdk") or "").strip()
    if sdk:
        if not os.path.isdir(sdk):
            raise Failed("找不到 Android SDK：" + sdk)
        env["ANDROID_HOME"] = sdk
        env["ANDROID_SDK_ROOT"] = sdk
    if (cfg.get("gradleUserHome") or "").strip():
        env["GRADLE_USER_HOME"] = cfg["gradleUserHome"].strip()
    # 工程里的 local.properties 优先于 ANDROID_HOME：它指着一个不存在的 SDK 目录时 gradle 会直接失败，先说清楚
    local_props = os.path.join(repo, "local.properties")
    if os.path.exists(local_props):
        with open(local_props, "r", encoding="utf-8", errors="replace") as f:
            m = re.search(r"^\s*sdk\.dir\s*=\s*(.+?)\s*$", f.read(), re.M)
        if m:
            sdk_dir = m.group(1).replace("\\:", ":").replace("\\\\", "\\")
            if not os.path.isdir(sdk_dir):
                raise Failed("%s 里的 sdk.dir 指向不存在的目录：%s\n把这一行改成 sdk.dir=%s，或删掉这个文件（会改用配置里的 androidSdk）"
                             % (local_props, sdk_dir, (sdk or r"E:\game\tools\android-sdk").replace("\\", "\\\\").replace(":", "\\:")))

    # ---- 1. 改版本号 ----
    with open(gradle_file, "r", encoding="utf-8", newline="") as f:
        original = f.read()
    text, n1 = re.subn(r"versionCode\s*=\s*\d+", "versionCode = %d" % ver_code, original, count=1)
    text, n2 = re.subn(r'versionName\s*=\s*"[^"]*"', 'versionName = "%s"' % ver_name, text, count=1)
    if n1 != 1 or n2 != 1:
        raise Failed("build.gradle.kts 里没找到 versionCode / versionName")
    with open(gradle_file, "w", encoding="utf-8", newline="") as f:
        f.write(text)
    log("① 版本号：versionName=%s  versionCode=%d" % (ver_name, ver_code), "step")
    rc, head = run_capture(["git", "-C", repo, "log", "--oneline", "-1"])
    log("   代码版本：" + decode(head).strip())

    built_ok = False
    try:
        # ---- 2. 打包 ----
        apk = os.path.join(repo, "app", "build", "outputs", "apk", "release", "app-release.apk")
        if os.path.exists(apk):
            os.remove(apk)
        log("② gradle 打 release 包（第一次 4~5 分钟）……", "step")
        rc, tail = run_cmd_stream([os.path.join(repo, "gradlew.bat"), "assembleRelease", "--console=plain",
                                   "-Pandroid.injected.signing.store.file=" + app["keystore"],
                                   "-Pandroid.injected.signing.store.password=" + app["storePassword"],
                                   "-Pandroid.injected.signing.key.alias=" + app["alias"],
                                   "-Pandroid.injected.signing.key.password=" + app["keyPassword"]],
                                  repo, env, log)
        if rc != 0 or not os.path.exists(apk):
            errs = [l for l in tail if "error" in l.lower() or "failed" in l.lower() or l.startswith("e:")]
            raise Failed("打包失败（exit=%d）：\n%s" % (rc, "\n".join((errs or tail)[-15:])))

        # ---- 3. 校验 ----
        log("③ 校验包名 / 版本 / 签名", "step")
        rc, out = run_capture([os.path.join(cfg["buildTools"], "aapt2.exe"), "dump", "badging", apk])
        first = decode(out).splitlines()[0] if out else ""
        m = re.search(r"name='([^']+)' versionCode='(\d+)' versionName='([^']*)'", first)
        if not m:
            raise Failed("读不出 APK 信息：" + first)
        if m.group(1) != app["package"] or int(m.group(2)) != ver_code or m.group(3) != ver_name:
            raise Failed("APK 信息不对：%s（应为 %s / %d / %s）" % (first, app["package"], ver_code, ver_name))
        rc, cert = run_capture([os.path.join(cfg["javaHome"], "bin", "keytool.exe"), "-exportcert",
                                "-keystore", app["keystore"], "-storepass", app["storePassword"], "-alias", app["alias"]])
        if rc != 0:
            raise Failed("读签名证书失败：" + decode(cert)[-300:])
        want = hashlib.sha256(cert).hexdigest()
        rc, out = run_capture(["cmd", "/c", os.path.join(cfg["buildTools"], "apksigner.bat"), "verify", "--print-certs", apk], env)
        got = re.search(r"SHA-256 digest: ([0-9a-f]{64})", decode(out))
        if rc != 0 or not got or got.group(1) != want:
            raise Failed("签名校验不通过：" + decode(out).strip()[-400:])
        size = os.path.getsize(apk)
        md5 = hashlib.md5(open(apk, "rb").read()).hexdigest()
        log("   包名 %s  版本 %s(%d)  签名 %s ✔  大小 %.1fMB  MD5 %s"
            % (app["package"], ver_name, ver_code, app["alias"], size / 1048576, md5))

        os.makedirs(cfg["outputDir"], exist_ok=True)
        stamp = datetime.datetime.now().strftime("%m%d_%H%M")
        keep = os.path.join(cfg["outputDir"], "%s_%s_%s.apk" % (os.path.splitext(app["apk"])[0], ver_name, stamp))
        shutil.copy2(apk, keep)
        log("   本地留一份：" + keep)
        built_ok = True
    finally:
        if not built_ok:
            with open(gradle_file, "w", encoding="utf-8", newline="") as f:
                f.write(original)
            log("   打包没成功，版本号已改回", "warn")

    if not opts.get("upload", True):
        with open(gradle_file, "w", encoding="utf-8", newline="") as f:
            f.write(original)
        log("✔ 只打包不上传，完成（没发布，build.gradle.kts 版本号已改回）。", "ok")
        return

    srv = Server(cfg, log)
    try:
        # ---- 4. 上传 ----
        soft = cfg["remoteSoftDir"].rstrip("/")
        name = app["apk"]
        log("④ 上传 %s → %s/%s" % (os.path.basename(keep), soft, name), "step")
        srv.upload(keep, "%s/%s.uploading" % (soft, name), progress)
        base_name = os.path.splitext(name)[0]
        _, out = srv.run((
            'cd %s && M=$(md5sum %s.uploading | cut -d" " -f1) && '
            'if [ "$M" != "%s" ]; then echo "MD5_BAD $M"; rm -f %s.uploading; exit 3; fi; '
            '[ -f %s ] && cp -f %s %s_prev.apk; mv -f %s.uploading %s && chmod 644 %s && echo UPLOAD_OK'
        ) % (soft, name, md5, name, name, name, base_name, name, name, name), allow_fail=True)
        if "UPLOAD_OK" not in out:
            raise Failed("服务器校验失败：" + out.strip()[-300:])
        progress("")
        log("   已覆盖 %s（MD5 一致，旧包留在 %s_prev.apk）" % (name, base_name))
        url = cfg["downloadBase"] + name
        try:
            with urllib.request.urlopen(urllib.request.Request(url, method="HEAD"), timeout=30) as r:
                cl = int(r.headers.get("Content-Length", "0"))
            log("   下载地址 %s 大小%s" % (url, "一致 ✔" if cl == size else " %d ≠ 本地 %d（CDN 可能还在旧缓存）" % (cl, size)),
                "dim" if cl == size else "warn")
        except Exception as e:
            log("   下载地址检查失败（不影响）：%s" % e, "warn")

        # ---- 5. 后端 App 配置 ----
        log("⑤ 同步后端 App 配置", "step")
        cur = srv.read_app_configs()
        upd = cur["app.update.config"]
        block = dict(upd.get(app["updateKey"]) or {})
        block["downloadUrl"] = url
        if opts.get("force"):
            block["enabled"] = True
            block["minVersion"] = ver_name
        block.setdefault("enabled", False)
        block.setdefault("minVersion", "")
        upd[app["updateKey"]] = block
        srv.write_config("app.update.config", upd)
        log("   强更 %s：%s，最低版本 %s，下载 %s" % (app["updateKey"], "开" if block["enabled"] else "关",
                                             block["minVersion"] or "-", url))
        if opts.get("latest") and app.get("latestKey"):
            lv = cur["app.latest.versions"]
            if lv is None:
                log("   线上没有 app.latest.versions 这一行，跳过登录最新版本（总后台 App配置 保存一次即可）", "warn")
            else:
                lv[app["latestKey"]] = ver_name
                srv.write_config("app.latest.versions", lv)
                log("   登录最新版本 %s = %s" % (app["latestKey"], ver_name))
        chk = srv.read_app_configs()
        if chk["app.update.config"].get(app["updateKey"]) != block:
            raise Failed("回读配置不一致，请到总后台 App配置 检查")
        log("   回读线上配置一致 ✔")
    finally:
        srv.close()

    # ---- 6. git ----
    if opts.get("git"):
        log("⑥ 提交版本号到 git", "step")
        rc, st = run_capture(["git", "-C", repo, "status", "--porcelain", "--", "app/build.gradle.kts"])
        if not decode(st).strip():
            log("   版本号没变化，不用提交")
        else:
            msg = "发版 %s %s（versionCode %d，安卓打包上传工具 → %s）" % (app["name"], ver_name, ver_code, app["apk"])
            # App 条目里自己写了 gitUser / gitEmail 就用它的（空 = 用那个仓库自己配置的身份），没写才用全局的
            git_user = ((app["gitUser"] if "gitUser" in app else cfg.get("gitUser")) or "").strip()
            git_email = ((app["gitEmail"] if "gitEmail" in app else cfg.get("gitEmail")) or "").strip()
            ident = []
            if git_user and git_email:
                ident = ["-c", "user.name=" + git_user, "-c", "user.email=" + git_email]
            rc, out = run_capture(["git", "-C", repo] + ident + ["commit", "-m", msg, "--", "app/build.gradle.kts"])
            if rc != 0:
                log("   提交失败（不影响已发布）：" + decode(out).strip()[-300:], "warn")
            else:
                proxy = ["-c", "http.proxy=" + cfg["gitProxy"].strip()] if (cfg.get("gitProxy") or "").strip() else []
                rc, out = run_capture(["git", "-C", repo] + proxy + ["push"])
                log("   已提交并推送" if rc == 0 else "   已提交，推送失败（不影响已发布）：" + decode(out).strip()[-300:],
                    "dim" if rc == 0 else "warn")
    log("✔ 全部完成：%s %s 已上线（%s）" % (app["name"], ver_name, cfg["downloadBase"] + app["apk"]), "ok")


def selftest():
    cfg = load_config()
    lines = []

    def log(s, tag=None):
        lines.append(s)
        print(s, flush=True)

    srv = Server(cfg, log)
    try:
        cur = srv.read_app_configs()
        log("读配置 OK：" + json.dumps(cur, ensure_ascii=False))
        fd, tmp = tempfile.mkstemp(suffix=".bin")
        os.write(fd, os.urandom(200000))
        os.close(fd)
        md5 = hashlib.md5(open(tmp, "rb").read()).hexdigest()
        remote = cfg["remoteSoftDir"].rstrip("/") + "/_apkrel_selftest.bin"
        srv.upload(tmp, remote, lambda s: None)
        _, out = srv.run("md5sum %s | cut -d' ' -f1; rm -f %s" % (remote, remote))
        log("上传 MD5 %s（本地 %s）" % ("一致" if out.strip() == md5 else "不一致: " + out.strip(), md5))
        os.remove(tmp)
        for a in cfg["apps"]:
            for p in (a["repo"], a["keystore"]):
                log("%s %s %s" % (a["name"], p, "OK" if os.path.exists(p) else "缺少"))
    finally:
        srv.close()


# ============================ 界面 ============================

def gui():
    import tkinter as tk
    from tkinter import messagebox, scrolledtext

    cfg = load_config()
    apps = cfg["apps"]
    online = {"cfg": None}
    q = queue.Queue()
    busy = {"v": False}
    logfile = {"f": None}

    root = tk.Tk()
    root.title("安卓打包上传（金凤凰 / 健康养生 / OTG / 金凤凰cs / 金凤凰2）")
    root.geometry("980x720")
    font = ("Microsoft YaHei UI", 10)

    top = tk.Frame(root, padx=10, pady=8)
    top.pack(fill="x")
    tk.Label(top, text="选择 App：", font=font).grid(row=0, column=0, sticky="nw")
    sel = tk.IntVar(value=0)
    info_labels = []
    for i, a in enumerate(apps):
        tk.Radiobutton(top, text="%s  →  %s" % (a["name"], a["apk"]), variable=sel, value=i, font=font,
                       command=lambda: on_select()).grid(row=i, column=1, sticky="w")
        lb = tk.Label(top, text="线上：读取中…", font=font, fg="#666")
        lb.grid(row=i, column=2, sticky="w", padx=12)
        info_labels.append(lb)

    row2 = tk.Frame(root, padx=10)
    row2.pack(fill="x")
    tk.Label(row2, text="版本号：", font=font).pack(side="left")
    ver = tk.StringVar()
    tk.Entry(row2, textvariable=ver, width=10, font=("Consolas", 13)).pack(side="left")
    tk.Label(row2, text="  versionCode：", font=font).pack(side="left")
    code = tk.StringVar()
    tk.Entry(row2, textvariable=code, width=8, font=("Consolas", 13)).pack(side="left")
    tk.Label(row2, text="（默认=版本号整数部分，和以前 Mac 上一样）", font=font, fg="#888").pack(side="left")

    def sync_code(*_):
        m = re.match(r"\s*(\d+)", ver.get())
        if m:
            code.set(m.group(1))
    ver.trace_add("write", sync_code)

    row3 = tk.Frame(root, padx=10, pady=4)
    row3.pack(fill="x")
    force = tk.BooleanVar(value=True)
    latest = tk.BooleanVar(value=True)
    dogit = tk.BooleanVar(value=True)
    only_build = tk.BooleanVar(value=False)
    tk.Checkbutton(row3, text="强制更新（最低版本 = 本次版本）", variable=force, font=font).pack(side="left")
    cb_latest = tk.Checkbutton(row3, text="登录提示最新版本", variable=latest, font=font)
    cb_latest.pack(side="left", padx=8)
    tk.Checkbutton(row3, text="版本号提交 git", variable=dogit, font=font).pack(side="left", padx=8)
    tk.Checkbutton(row3, text="只打包不上传", variable=only_build, font=font, fg="#a00").pack(side="left", padx=8)

    row4 = tk.Frame(root, padx=10, pady=4)
    row4.pack(fill="x")
    btn = tk.Button(row4, text="开始打包上传", font=("Microsoft YaHei UI", 12, "bold"), bg="#1677ff", fg="white",
                    width=16, command=lambda: start())
    btn.pack(side="left")
    tk.Button(row4, text="刷新线上版本", font=font, command=lambda: refresh()).pack(side="left", padx=10)
    status = tk.Label(row4, text="", font=("Consolas", 10), fg="#555")
    status.pack(side="left", padx=10)

    txt = scrolledtext.ScrolledText(root, font=("Consolas", 10), wrap="word")
    txt.pack(fill="both", expand=True, padx=10, pady=(4, 10))
    txt.tag_config("step", foreground="#1677ff", font=("Microsoft YaHei UI", 10, "bold"))
    txt.tag_config("ok", foreground="#08a000", font=("Microsoft YaHei UI", 11, "bold"))
    txt.tag_config("warn", foreground="#d46b08")
    txt.tag_config("err", foreground="#d00000", font=("Microsoft YaHei UI", 10, "bold"))
    txt.tag_config("dim", foreground="#888")

    def log(s, tag=None):
        q.put(("log", s, tag))

    def progress(s):
        q.put(("status", s, None))

    def pump():
        try:
            while True:
                kind, s, tag = q.get_nowait()
                if kind == "log":
                    txt.insert("end", s + "\n", tag or "")
                    txt.see("end")
                    if logfile["f"]:
                        logfile["f"].write(s + "\n")
                        logfile["f"].flush()
                elif kind == "status":
                    status.config(text=s[-90:])
                elif kind == "online":
                    show_online()
                elif kind == "done":
                    busy["v"] = False
                    btn.config(state="normal", text="开始打包上传")
                    if logfile["f"]:
                        logfile["f"].close()
                        logfile["f"] = None
                    refresh()
        except queue.Empty:
            pass
        root.after(100, pump)

    def show_online():
        c = online["cfg"]
        for i, a in enumerate(apps):
            if not c:
                info_labels[i].config(text="线上：读取失败")
                continue
            b = c["app.update.config"].get(a["updateKey"]) or {}
            lv = (c["app.latest.versions"] or {}).get(a["latestKey"], "") if a.get("latestKey") else ""
            s = "线上：强更%s %s" % ("开" if b.get("enabled") else "关", b.get("minVersion") or "-")
            if a.get("latestKey"):
                s += "   最新 %s" % (lv or "-")
            info_labels[i].config(text=s)
        on_select()

    def on_select():
        a = apps[sel.get()]
        cb_latest.config(state="normal" if a.get("latestKey") else "disabled")
        c = online["cfg"]
        if c and not busy["v"]:
            b = c["app.update.config"].get(a["updateKey"]) or {}
            cur = b.get("minVersion") or ""
            if a.get("latestKey"):
                lv = (c["app.latest.versions"] or {}).get(a["latestKey"], "")
                if lv and (not cur or version_tuple(lv) > version_tuple(cur)):
                    cur = lv
            m = re.match(r"(\d+)", cur)
            ver.set("%d.0" % (int(m.group(1)) + 1) if m else "1.0")

    def refresh():
        def work():
            srv = None
            try:
                srv = Server(cfg, log)
                online["cfg"] = srv.read_app_configs()
            except Exception as e:
                online["cfg"] = None
                log("读线上配置失败：%s" % e, "err")
            finally:
                if srv:
                    srv.close()
            q.put(("online", None, None))
        threading.Thread(target=work, daemon=True).start()

    def start():
        if busy["v"]:
            return
        a = apps[sel.get()]
        try:
            vn = normalize_version(ver.get())
            vc = int(code.get().strip())
            if vc <= 0:
                raise ValueError
        except ValueError as e:
            messagebox.showerror("版本号", str(e) or "versionCode 要是正整数")
            return
        c = online["cfg"]
        warn = ""
        if c:
            b = c["app.update.config"].get(a["updateKey"]) or {}
            if b.get("minVersion") and version_tuple(vn) <= version_tuple(b["minVersion"]):
                warn = "\n\n⚠ 本次版本 %s 不高于线上强更版本 %s，已装的手机不会提示更新。" % (vn, b["minVersion"])
        if only_build.get():
            what = "只打包，不上传、不改后端。"
        else:
            what = "打包后覆盖线上 %s%s%s%s。" % (
                a["apk"],
                "，强更最低版本设为 %s" % vn if force.get() else "，强更设置不变",
                "，登录最新版本设为 %s" % vn if latest.get() and a.get("latestKey") else "",
                "，版本号提交 git" if dogit.get() else "")
        if not messagebox.askyesno("确认", "%s  版本 %s（versionCode %d）\n\n%s%s" % (a["name"], vn, vc, what, warn)):
            return
        busy["v"] = True
        btn.config(state="disabled", text="进行中…")
        txt.delete("1.0", "end")
        os.makedirs(cfg["outputDir"], exist_ok=True)
        logfile["f"] = open(os.path.join(cfg["outputDir"], "日志_%s_%s.txt" % (
            os.path.splitext(a["apk"])[0], datetime.datetime.now().strftime("%Y%m%d_%H%M%S"))), "w", encoding="utf-8")
        opts = {"force": force.get(), "latest": latest.get(), "git": dogit.get(), "upload": not only_build.get()}
        log("%s  %s  版本 %s(%d)" % (datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S"), a["name"], vn, vc), "step")

        def work():
            try:
                release(cfg, a, vn, vc, opts, log, progress)
            except Failed as e:
                log("✘ " + str(e), "err")
            except Exception as e:
                log("✘ 出错：%r" % e, "err")
            finally:
                q.put(("status", "", None))
                q.put(("done", None, None))
        threading.Thread(target=work, daemon=True).start()

    def on_close():
        if busy["v"] and not messagebox.askyesno("退出", "还在打包/上传，确定退出？"):
            return
        root.destroy()

    root.protocol("WM_DELETE_WINDOW", on_close)
    log("配置文件：%s（路径、签名、上传文件名都在里面）" % CONFIG_PATH, "dim")
    refresh()
    pump()
    root.mainloop()


if __name__ == "__main__":
    if "--selftest" in sys.argv:
        selftest()
    elif "--build-only" in sys.argv:
        # 调试：--build-only <App序号> <版本号>
        i, v = int(sys.argv[2]), sys.argv[3]
        c = load_config()
        vn = normalize_version(v)
        release(c, c["apps"][i], vn, int(vn.split(".")[0]), {"upload": False},
                lambda s, t=None: print(s, flush=True), lambda s: None)
    else:
        gui()
