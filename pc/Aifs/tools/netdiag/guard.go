// 守护模式（--guard）：同行软件在本机卡我们的登录 / 不让装（给进程限速、丢包、改代理 / hosts / 防火墙、
// 甚至硬杀我们的安装器）。这个模式静默跑一遍诊断，把「确定是同行在卡我们」那几项直接自动清掉，有发现才上传报告。
//
// 怎么被拉起（PC 编译打包由另一个 AI 负责，见 E:\yql\PC守护-netdiag-guard-说明-给那边AI.md）：
//   - 首选：zjc_worker 系统服务（已是 SYSTEM 权限 + 看门狗 + 被杀 1 秒自动拉回）定时 `netdiag.exe --guard`；
//     SYSTEM 身份本身是管理员，不弹 UAC，能清驱动 / 停服务。
//   - 兜底：Aifs 进主页后下载 netdiag.exe 拉起一次（非管理员时只做不需要管理员的几项）。
//
// 和手动双击那版的区别：不提权弹窗、不问 y/n、不开记事本、不打印控制台；
//   只自动修「能明确判定是别人在卡我们」的项（同行流量驱动 / 限速软件、系统代理指向死端口、
//   hosts 劫持我们的域名、防火墙拦我们的程序、DNS 劫持等）；**不碰需要重启的 Winsock 重置、不改系统时间**。
package main

import (
	"fmt"
	"os"
	"path/filepath"
	"time"

	"golang.org/x/sys/windows/registry"
)

// 守护模式允许自动修的项（fixDef.ID）。排除 winsock（要重启）、time（动系统时钟）。
var guardAutoFix = map[string]bool{
	"proxy":       true, // 系统代理指向死端口 / PAC / 自动检测
	"machineproxy": true,
	"proxypolicy": true,
	"offline":     true,
	"secproto":    true,
	"winhttp":     true,
	"env":         true,
	"hostsdb":     true,
	"hosts":       true, // hosts 劫持我们 / 常用域名（修复前会先备份）
	"dns":         true,
	"nrpt":        true,
	"ncsi":        true,
	"appinit":     true,
	"fwdefault":   true,
	"fwrules":     true,
	"svc":         true,
	"shaper":      true, // 同行的 WinDivert 流量驱动 / NetLimiter 限速软件 —— 卡流量的主因
}

// 守护一次最多跑这么久，超了也不卡住拉起它的服务。
const guardMaxRun = 4 * time.Minute

func runGuard() {
	guardQuiet = true
	done := make(chan struct{})
	go func() {
		guardOnce()
		close(done)
	}()
	select {
	case <-done:
	case <-time.After(guardMaxRun):
		guardLog("守护超时 %v，本次结束", guardMaxRun)
	}
}

func guardOnce() {
	defer func() {
		if e := recover(); e != nil {
			guardLog("守护 panic: %v", e)
		}
	}()

	elevated := isElevated()
	account := guardAccount()
	pcName, _ := os.Hostname()
	guardLog("守护开始：管理员=%v 账号=%s 电脑=%s v%s", elevated, orDash(account), pcName, toolVersion)

	st := &State{Elevated: elevated}
	r := newReport()
	r.Linef("金凤凰 网络诊断报告（守护模式）  工具版本 %s", toolVersion)
	r.Linef("时间：%s", time.Now().Format("2006-01-02 15:04:05"))
	r.Linef("账号：%s    电脑名：%s    管理员身份：%s", orDash(account), pcName, yesNo(elevated))

	runAllChecks(r, st)

	before := len(r.Findings)
	fixed := guardRepairs(r, st)
	guardLog("诊断发现 %d 项；自动修复 %d 项", before, fixed)

	// 修过东西 → 复测一遍，报告更真实
	if fixed > 0 {
		r.Section("修复后复测")
		fresh := &State{Elevated: st.Elevated}
		gatherListenersQuiet(fresh)
		checkWinInetProxy(r, fresh)
		checkWinHTTP(r, fresh)
		checkResolution(r, fresh)
		checkConnectivity(r, fresh)
		checkShaper(r, fresh)
	}

	// 有发现（诊断到的问题）才上传，避免干净机器每次守护都上报一堆空报告。
	if before == 0 {
		guardLog("没有发现同行卡我们的痕迹，不上传")
		return
	}
	prefix := "【守护】"
	if fixed > 0 {
		prefix = "【守护·已自动处理】"
	}
	if err := uploadReport(r, account, pcName, prefix); err != nil {
		guardLog("上传报告失败：%v", err)
	} else {
		guardLog("报告已上传（总后台可见）")
	}
}

// guardRepairs：按 guardAutoFix 白名单静默修，返回修了几项。不问 y/n、不提权。
func guardRepairs(r *Report, st *State) int {
	need := map[string]bool{}
	for _, f := range r.Findings {
		if f.Fix != "" {
			need[f.Fix] = true
		}
	}
	if len(need) == 0 {
		return 0
	}
	r.Section("守护自动处理")
	fixed := 0
	for _, fx := range fixes {
		if !need[fx.ID] || !guardAutoFix[fx.ID] {
			continue
		}
		if fx.Admin && !st.Elevated {
			r.Linef("跳过「%s」：需要管理员身份（非 SYSTEM / 管理员拉起）", fx.Title)
			guardLog("跳过需管理员的「%s」", fx.Title)
			continue
		}
		if err := fx.Run(r, st); err != nil {
			r.Linef("处理「%s」失败：%v", fx.Title, err)
			guardLog("处理「%s」失败：%v", fx.Title, err)
			continue
		}
		fixed++
		r.Linef("已自动处理「%s」", fx.Title)
		guardLog("已自动处理「%s」", fx.Title)
	}
	return fixed
}

// guardAccount：守护没有交互，直接读 PC 端登录时写的账号（和手动版默认值同一处）。
func guardAccount() string {
	v, _ := regString(registry.CURRENT_USER, `Software\Aifs\Login`, "lastUsername")
	return v
}

// guardLog：守护日志写到 exe 旁边 netdiag_guard.txt（排查用；滚动到 ~256KB 清一次）。
func guardLog(format string, a ...any) {
	exe, err := os.Executable()
	if err != nil {
		return
	}
	p := filepath.Join(filepath.Dir(exe), "netdiag_guard.txt")
	if fi, e := os.Stat(p); e == nil && fi.Size() > 256*1024 {
		_ = os.Remove(p)
	}
	f, e := os.OpenFile(p, os.O_CREATE|os.O_WRONLY|os.O_APPEND, 0644)
	if e != nil {
		return
	}
	defer f.Close()
	fmt.Fprintf(f, "%s %s\r\n", time.Now().Format("2006-01-02 15:04:05"), fmt.Sprintf(format, a...))
}
