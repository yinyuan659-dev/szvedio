// netdiag：PC 网络诊断工具。查同行软件把电脑网络搞乱的手法（系统代理指向死端口、PAC、hosts、DNS、
// Winsock LSP、防火墙出站拦截、NCSI 探测被改等），中文报告存桌面并直连上传服务器，可逐项确认一键修复。
package main

import (
	"bufio"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"time"

	"golang.org/x/sys/windows"
	"golang.org/x/sys/windows/registry"
)

const toolVersion = "1.0.0"

var stdin = bufio.NewReader(os.Stdin)

func main() {
	// 守护模式（zjc_worker 系统服务定时拉起，或 PC 端登录后拉起）：静默诊断 + 自动清同行卡我们的手法，有发现才上传。
	//   不弹窗、不提权、不开记事本；见 guard.go。
	if hasArg("--guard") {
		runGuard()
		return
	}

	_ = windows.SetConsoleOutputCP(65001)
	_ = windows.SetConsoleCP(65001)
	setConsoleTitle("金凤凰 网络诊断工具 v" + toolVersion)

	elevated := isElevated()
	if !elevated && !hasArg("--no-elevate") && relaunchElevated() {
		return
	}

	fmt.Println("==============================================================")
	fmt.Println("  金凤凰 网络诊断工具 v" + toolVersion)
	fmt.Println("  检查电脑网络有没有被别的软件改乱（代理 / hosts / DNS / 防火墙等）")
	fmt.Println("==============================================================")
	if !elevated {
		fmt.Println("  提示：当前不是管理员身份，只能诊断和修复部分项目。")
		fmt.Println("        要修复全部项目，请右键本程序 →「以管理员身份运行」。")
	}
	fmt.Println()

	account := askAccount()
	pcName, _ := os.Hostname()

	st := &State{Elevated: elevated}
	r := newReport()
	r.Linef("金凤凰 网络诊断报告  工具版本 %s", toolVersion)
	r.Linef("时间：%s", time.Now().Format("2006-01-02 15:04:05"))
	r.Linef("账号：%s    电脑名：%s    管理员身份：%s", orDash(account), pcName, yesNo(elevated))

	fmt.Println()
	fmt.Println("正在检查，大约需要 30 秒 ~ 1 分钟，请稍候……")
	runAllChecks(r, st)

	reportPath := saveReport(r, "")
	printSummary(r)
	uploadAndTell(r, account, pcName, "")

	if fixed := runRepairs(r, st); fixed {
		fmt.Println()
		fmt.Println("正在复测网络……")
		r.Section("修复后复测")
		before := len(r.Findings)
		recheck(r, st)
		after := r.Findings[before:]
		if len(after) == 0 {
			r.Linef("复测：未再发现问题")
			fmt.Println("  复测：未再发现问题。")
		}
		reportPath = saveReport(r, reportPath)
		uploadAndTell(r, account, pcName, "【修复后】")
	}

	if reportPath != "" && !hasArg("--no-open") {
		_ = exec.Command("notepad.exe", reportPath).Start()
	}
	fmt.Println()
	fmt.Println("按回车键退出……")
	_, _ = stdin.ReadString('\n')
}

func runAllChecks(r *Report, st *State) {
	checkSystemInfo(r, st)
	gatherListeners(r, st)
	checkWinInetProxy(r, st)
	checkProxyPolicies(r, st)
	checkWinHTTP(r, st)
	checkEnvProxy(r, st)
	checkHosts(r, st)
	checkAdaptersDNS(r, st)
	checkResolution(r, st)
	checkNRPT(r, st)
	checkServices(r, st)
	checkNCSI(r, st)
	checkWinsock(r, st)
	checkAppInit(r, st)
	checkFirewall(r, st)
	checkRoutes(r, st)
	checkConnectivity(r, st)
	checkTraces(r, st)
	checkShaper(r, st)
}

// 修复后只复测会被修复影响的项目
func recheck(r *Report, st *State) {
	fresh := &State{Elevated: st.Elevated}
	gatherListenersQuiet(fresh)
	checkWinInetProxy(r, fresh)
	checkWinHTTP(r, fresh)
	checkResolution(r, fresh)
	checkConnectivity(r, fresh)
}

func askAccount() string {
	def, _ := regString(registry.CURRENT_USER, `Software\Aifs\Login`, "lastUsername")
	if def != "" {
		fmt.Printf("请输入您的登录账号（直接回车 = %s）：", def)
	} else {
		fmt.Print("请输入您的登录账号（可直接回车跳过）：")
	}
	line, _ := stdin.ReadString('\n')
	line = strings.TrimSpace(line)
	if line == "" {
		return def
	}
	if len(line) > 64 {
		line = line[:64]
	}
	return line
}

func printSummary(r *Report) {
	fmt.Println()
	fmt.Println("==================== 诊断结果 ====================")
	if len(r.Findings) == 0 {
		fmt.Println("  没有发现网络被改动的痕迹。")
		return
	}
	for i, f := range r.Findings {
		fmt.Printf("  %d. [%s] %s\n", i+1, levelName(f.Level), f.Text)
	}
}

func saveReport(r *Report, path string) string {
	if path == "" {
		dir := desktopDir()
		path = filepath.Join(dir, "网络诊断报告_"+time.Now().Format("20060102_150405")+".txt")
	}
	data := append([]byte{0xEF, 0xBB, 0xBF}, []byte(r.Text())...)
	if err := os.WriteFile(path, data, 0644); err != nil {
		exe, _ := os.Executable()
		path = filepath.Join(filepath.Dir(exe), filepath.Base(path))
		if err2 := os.WriteFile(path, data, 0644); err2 != nil {
			fmt.Println("  报告保存失败：", err2)
			return ""
		}
	}
	fmt.Println()
	fmt.Println("  报告已保存：", path)
	return path
}

func uploadAndTell(r *Report, account, pcName, prefix string) {
	fmt.Print("  正在上传报告到服务器（不走代理）…… ")
	if err := uploadReport(r, account, pcName, prefix); err != nil {
		fmt.Println("失败：", err)
		fmt.Println("  可以把桌面上的报告文件直接发给客服。")
		return
	}
	fmt.Println("成功，客服后台已能看到。")
}

func desktopDir() string {
	for _, a := range os.Args[1:] {
		if strings.HasPrefix(a, "--out=") {
			return strings.TrimPrefix(a, "--out=")
		}
	}
	if p, ok := regString(registry.CURRENT_USER, `Software\Microsoft\Windows\CurrentVersion\Explorer\User Shell Folders`, "Desktop"); ok && p != "" {
		if fi, err := os.Stat(p); err == nil && fi.IsDir() {
			return p
		}
	}
	return filepath.Join(os.Getenv("USERPROFILE"), "Desktop")
}

func isElevated() bool {
	return windows.GetCurrentProcessToken().IsElevated()
}

func relaunchElevated() bool {
	exe, err := os.Executable()
	if err != nil {
		return false
	}
	cwd, _ := os.Getwd()
	verb, _ := windows.UTF16PtrFromString("runas")
	file, _ := windows.UTF16PtrFromString(exe)
	args, _ := windows.UTF16PtrFromString("--no-elevate")
	dir, _ := windows.UTF16PtrFromString(cwd)
	return windows.ShellExecute(0, verb, file, args, dir, windows.SW_SHOWNORMAL) == nil
}

func hasArg(a string) bool {
	for _, x := range os.Args[1:] {
		if strings.EqualFold(x, a) {
			return true
		}
	}
	return false
}

func setConsoleTitle(t string) {
	p, _ := windows.UTF16PtrFromString(t)
	proc := windows.NewLazySystemDLL("kernel32.dll").NewProc("SetConsoleTitleW")
	_, _, _ = proc.Call(uintptr(unsafePointer(p)))
}

func askYes(prompt string) bool {
	fmt.Print(prompt)
	line, _ := stdin.ReadString('\n')
	line = strings.ToLower(strings.TrimSpace(line))
	return line == "y" || line == "yes" || line == "是" || line == "1"
}

func orDash(s string) string {
	if s == "" {
		return "-"
	}
	return s
}

func yesNo(b bool) string {
	if b {
		return "是"
	}
	return "否"
}
