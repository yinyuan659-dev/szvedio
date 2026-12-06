package main

import (
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"time"
	"unsafe"

	"golang.org/x/sys/windows"
	"golang.org/x/sys/windows/registry"
)

type fixDef struct {
	ID     string
	Title  string
	Admin  bool
	Reboot bool
	Run    func(r *Report, st *State) error
}

var fixes = []fixDef{
	{"proxy", "关闭系统代理（含自动代理脚本 PAC、自动检测）", false, false, fixProxy},
	{"machineproxy", "关闭整机代理", true, false, fixMachineProxy},
	{"proxypolicy", "删除锁定代理的策略", false, false, fixProxyPolicy},
	{"offline", "关闭「脱机工作」", false, false, fixOffline},
	{"secproto", "恢复系统 HTTPS 协议默认设置（TLS 1.2）", false, false, fixSecProto},
	{"winhttp", "重置 WinHTTP 代理为直连", true, false, fixWinHTTP},
	{"env", "删除代理环境变量", false, false, fixEnv},
	{"hostsdb", "hosts 文件位置改回默认", true, false, fixHostsDB},
	{"hosts", "备份并还原 hosts 文件为系统默认", true, false, fixHosts},
	{"dns", "网卡 DNS 改回自动获取并清空 DNS 缓存", true, false, fixDNS},
	{"nrpt", "删除 DNS 策略表规则", true, false, fixNRPT},
	{"ncsi", "恢复 Windows 联网检测默认设置", true, false, fixNCSI},
	{"appinit", "关闭 AppInit_DLLs 注入", true, false, fixAppInit},
	{"fwdefault", "防火墙出站默认改回「允许」", true, false, fixFwDefault},
	{"fwrules", "禁用上面列出的出站拦截规则", true, false, fixFwRules},
	{"svc", "恢复被禁用的网络系统服务", true, false, fixServices},
	{"time", "按服务器时间校正系统时间", true, false, fixTime},
	{"shaper", "清除同行的流量操控驱动 / 停用限速软件（WinDivert / NetLimiter）", true, false, fixShaper},
	{"winsock", "重置 Winsock（清除所有第三方 LSP，需要重启电脑）", true, true, fixWinsock},
}

// runRepairs 逐项问用户要不要修；返回是否修过任何一项
func runRepairs(r *Report, st *State) bool {
	need := map[string][]Finding{}
	for _, f := range r.Findings {
		if f.Fix != "" {
			need[f.Fix] = append(need[f.Fix], f)
		}
	}
	if len(need) == 0 {
		return false
	}
	fmt.Println()
	fmt.Println("==================== 一键修复（每项都会先问您） ====================")
	r.Section("修复记录")
	fixed := false
	for _, fx := range fixes {
		fs, ok := need[fx.ID]
		if !ok {
			continue
		}
		fmt.Println()
		fmt.Printf("【%s】\n", fx.Title)
		for _, f := range fs {
			fmt.Printf("    · %s\n", f.Text)
		}
		if fx.ID == "fwrules" {
			for _, b := range st.FwRules {
				fmt.Printf("      规则：%s（%s）\n", b.Name, orDash(b.Program))
			}
		}
		if fx.Admin && !st.Elevated {
			fmt.Println("    需要管理员身份，已跳过。请右键本程序 →「以管理员身份运行」后再修。")
			r.Linef("跳过「%s」：不是管理员身份", fx.Title)
			continue
		}
		prompt := "    修复这一项？输入 y 回车 = 修复，直接回车 = 跳过："
		if fx.Reboot {
			fmt.Println("    注意：Winsock 重置会清掉所有第三方网络组件（含 VPN / 加速器的组件），完成后必须重启电脑，部分这类软件可能要重装。")
			prompt = "    确定要重置 Winsock 吗？输入 y 回车 = 重置，直接回车 = 跳过："
		}
		if !askYes(prompt) {
			r.Linef("用户跳过「%s」", fx.Title)
			continue
		}
		if err := fx.Run(r, st); err != nil {
			fmt.Println("    修复失败：", err)
			r.Linef("修复「%s」失败：%v", fx.Title, err)
			continue
		}
		fixed = true
		fmt.Println("    已修复。")
		r.Linef("已修复「%s」", fx.Title)
		if fx.ID == "proxy" {
			fmt.Println("    如果重启电脑后又被改回去，说明有软件开机自动改，报告里的「开机启动项」「近期安装的软件」能看到嫌疑程序。")
		}
		if fx.Reboot {
			fmt.Println("    请保存好其它工作后重启电脑。")
		}
	}
	return fixed
}

// ---------------- 各项修复 ----------------

var (
	procInternetSetOptionW  = windows.NewLazySystemDLL("wininet.dll").NewProc("InternetSetOptionW")
	procSendMessageTimeoutW = windows.NewLazySystemDLL("user32.dll").NewProc("SendMessageTimeoutW")
)

type perConnOption struct {
	Option uint32
	_      uint32
	Value  uint64
}

type perConnOptionList struct {
	Size        uint32
	Connection  *uint16
	OptionCount uint32
	OptionError uint32
	Options     *perConnOption
}

// setDirect 用系统接口把某个连接（"" = 局域网）设成直连，等同于在「Internet 选项 → 局域网设置」里全部取消勾选
func setDirect(conn string) error {
	opts := []perConnOption{
		{Option: 1, Value: 1}, // INTERNET_PER_CONN_FLAGS = PROXY_TYPE_DIRECT
		{Option: 2, Value: 0}, // INTERNET_PER_CONN_PROXY_SERVER = NULL
		{Option: 4, Value: 0}, // INTERNET_PER_CONN_AUTOCONFIG_URL = NULL
	}
	list := perConnOptionList{OptionCount: uint32(len(opts)), Options: &opts[0]}
	if conn != "" {
		list.Connection, _ = windows.UTF16PtrFromString(conn)
	}
	list.Size = uint32(unsafe.Sizeof(list))
	ret, _, err := procInternetSetOptionW.Call(0, 75, uintptr(unsafe.Pointer(&list)), uintptr(list.Size))
	if ret == 0 {
		return err
	}
	return nil
}

func notifyInetChanged() {
	_, _, _ = procInternetSetOptionW.Call(0, 39, 0, 0) // INTERNET_OPTION_SETTINGS_CHANGED
	_, _, _ = procInternetSetOptionW.Call(0, 37, 0, 0) // INTERNET_OPTION_REFRESH
}

func fixProxy(r *Report, st *State) error {
	conns := st.ProxyConns
	if len(conns) == 0 {
		conns = []string{""}
	}
	var errs []string
	for _, c := range conns {
		if err := setDirect(c); err != nil {
			name := c
			if name == "" {
				name = "局域网"
			}
			errs = append(errs, name+"："+err.Error())
		}
	}
	_ = regSetDword(registry.CURRENT_USER, keyIS, "ProxyEnable", 0)
	_ = regDelete(regRef{registry.CURRENT_USER, keyIS, "AutoConfigURL"})
	_ = regDelete(regRef{registry.CURRENT_USER, keyIS, "ProxyServer"})
	notifyInetChanged()
	if en, _ := regInt(registry.CURRENT_USER, keyIS, "ProxyEnable"); en != 0 {
		return errors.New("ProxyEnable 改不掉（可能被别的程序锁定），请先退出可疑软件再试")
	}
	if len(errs) > 0 {
		return errors.New(strings.Join(errs, "；"))
	}
	return nil
}

func directBlob(b []byte) []byte {
	out := append([]byte{}, b...)
	if len(out) >= 12 {
		c := le32(out[4:]) + 1
		out[4], out[5], out[6], out[7] = byte(c), byte(c>>8), byte(c>>16), byte(c>>24)
		out[8], out[9], out[10], out[11] = 1, 0, 0, 0
	}
	return out
}

func fixMachineProxy(r *Report, st *State) error {
	if err := regSetDword(registry.LOCAL_MACHINE, keyIS, "ProxyEnable", 0); err != nil {
		return err
	}
	_ = regDelete(regRef{registry.LOCAL_MACHINE, keyIS, "AutoConfigURL"})
	_ = regDelete(regRef{registry.LOCAL_MACHINE, keyIS, "ProxyServer"})
	if b, ok := regBinary(registry.LOCAL_MACHINE, keyConn, "DefaultConnectionSettings"); ok {
		k, _, err := registry.CreateKey(registry.LOCAL_MACHINE, keyConn, registry.SET_VALUE)
		if err == nil {
			_ = k.SetBinaryValue("DefaultConnectionSettings", directBlob(b))
			k.Close()
		}
	}
	notifyInetChanged()
	return nil
}

func deleteRefs(refs []regRef, elevated bool) error {
	var errs []string
	for _, v := range refs {
		if v.Root == registry.LOCAL_MACHINE && !elevated {
			errs = append(errs, v.String()+"（需要管理员身份）")
			continue
		}
		if err := regDelete(v); err != nil {
			errs = append(errs, v.String()+"："+err.Error())
		}
	}
	if len(errs) > 0 {
		return errors.New(strings.Join(errs, "；"))
	}
	return nil
}

func fixProxyPolicy(r *Report, st *State) error {
	err := deleteRefs(st.PolicyValues, st.Elevated)
	notifyInetChanged()
	return err
}

func fixOffline(r *Report, st *State) error {
	err := regSetDword(registry.CURRENT_USER, keyIS, "GlobalUserOffline", 0)
	notifyInetChanged()
	return err
}

func fixSecProto(r *Report, st *State) error {
	err := deleteRefs(st.SecProto, st.Elevated)
	notifyInetChanged()
	return err
}

func fixWinHTTP(r *Report, st *State) error {
	sys := os.Getenv("SystemRoot")
	if err := runHidden(30*time.Second, filepath.Join(sys, `System32\netsh.exe`), "winhttp", "reset", "proxy"); err != nil {
		return err
	}
	if wow := filepath.Join(sys, `SysWOW64\netsh.exe`); fileExists(wow) {
		_ = runHidden(30*time.Second, wow, "winhttp", "reset", "proxy")
	}
	return nil
}

func fixEnv(r *Report, st *State) error {
	err := deleteRefs(st.EnvValues, st.Elevated)
	env, _ := windows.UTF16PtrFromString("Environment")
	var res uintptr
	_, _, _ = procSendMessageTimeoutW.Call(0xFFFF, 0x001A, 0, uintptr(unsafe.Pointer(env)), 2, 5000, uintptr(unsafe.Pointer(&res)))
	return err
}

func fixHostsDB(r *Report, st *State) error {
	k, _, err := registry.CreateKey(registry.LOCAL_MACHINE, keyTcpip, registry.SET_VALUE)
	if err != nil {
		return err
	}
	defer k.Close()
	if err := k.SetExpandStringValue("DataBasePath", `%SystemRoot%\System32\drivers\etc`); err != nil {
		return err
	}
	st.HostsPath = filepath.Join(os.Getenv("SystemRoot"), `System32\drivers\etc\hosts`)
	return nil
}

const defaultHosts = "# Copyright (c) 1993-2009 Microsoft Corp.\r\n#\r\n" +
	"# This is a sample HOSTS file used by Microsoft TCP/IP for Windows.\r\n#\r\n" +
	"# This file contains the mappings of IP addresses to host names. Each\r\n" +
	"# entry should be kept on an individual line. The IP address should\r\n" +
	"# be placed in the first column followed by the corresponding host name.\r\n" +
	"# The IP address and the host name should be separated by at least one\r\n# space.\r\n#\r\n" +
	"# Additionally, comments (such as these) may be inserted on individual\r\n" +
	"# lines or following the machine name denoted by a '#' symbol.\r\n#\r\n" +
	"# For example:\r\n#\r\n#      102.54.94.97     rhino.acme.com          # source server\r\n" +
	"#       38.25.63.10     x.acme.com              # x client host\r\n\r\n" +
	"# localhost name resolution is handled within DNS itself.\r\n" +
	"#\t127.0.0.1       localhost\r\n#\t::1             localhost\r\n"

func fixHosts(r *Report, st *State) error {
	path := st.HostsPath
	if path == "" {
		path = filepath.Join(os.Getenv("SystemRoot"), `System32\drivers\etc\hosts`)
	}
	if p, err := windows.UTF16PtrFromString(path); err == nil {
		_ = windows.SetFileAttributes(p, windows.FILE_ATTRIBUTE_NORMAL)
	}
	if old, err := os.ReadFile(path); err == nil {
		bak := path + ".netdiag_bak_" + time.Now().Format("20060102_150405")
		if err := os.WriteFile(bak, old, 0644); err != nil {
			return fmt.Errorf("备份失败：%v", err)
		}
		r.Linef("原 hosts 已备份到 %s", bak)
		fmt.Println("    原 hosts 已备份到", bak)
	}
	if err := os.WriteFile(path, []byte(defaultHosts), 0644); err != nil {
		return err
	}
	_ = runHidden(20*time.Second, "ipconfig.exe", "/flushdns")
	return nil
}

func fixDNS(r *Report, st *State) error {
	dhcp := map[int]bool{}
	for _, a := range st.Adapters {
		dhcp[a.Idx] = a.Dhcp
	}
	var errs []string
	for idx, desc := range st.DNSReset {
		var script string
		if dhcp[idx] {
			// DHCP 开着：改回自动获取，让 DHCP 下发 DNS
			script = fmt.Sprintf("Set-DnsClientServerAddress -InterfaceIndex %d -ResetServerAddresses -ErrorAction Stop", idx)
		} else {
			// ⭐ 静态 IP（DHCP=否，常见于网吧无盘机）：绝不能 reset 成「自动获取」——
			//   没有 DHCP 下发，DNS 会被清空，全机域名解析（含切换账号重新登录）全部失败。
			//   改为直接写入可用的公共 DNS。
			script = fmt.Sprintf("Set-DnsClientServerAddress -InterfaceIndex %d -ServerAddresses ('223.5.5.5','119.29.29.29') -ErrorAction Stop", idx)
			r.Linef("网卡「%s」是静态 IP，DNS 设为公共 DNS 223.5.5.5 / 119.29.29.29（不改成自动获取，避免 DNS 被清空）", desc)
		}
		if _, err := psRun(script, 30*time.Second); err != nil {
			errs = append(errs, desc+"："+err.Error())
		}
	}
	_ = runHidden(20*time.Second, "ipconfig.exe", "/flushdns")
	if len(errs) > 0 {
		return errors.New(strings.Join(errs, "；"))
	}
	return nil
}

func fixNRPT(r *Report, st *State) error {
	var errs []string
	for _, v := range st.NRPTKeys {
		k, err := registry.OpenKey(v.Root, v.Path, registry.ALL_ACCESS)
		if err != nil {
			errs = append(errs, err.Error())
			continue
		}
		if err := registry.DeleteKey(k, v.Name); err != nil {
			errs = append(errs, v.Name+"："+err.Error())
		}
		k.Close()
	}
	_ = runHidden(20*time.Second, "ipconfig.exe", "/flushdns")
	if len(errs) > 0 {
		return errors.New(strings.Join(errs, "；"))
	}
	return nil
}

func fixNCSI(r *Report, st *State) error {
	for _, d := range ncsiDefaults {
		var err error
		if d.Str == "" {
			err = regSetDword(registry.LOCAL_MACHINE, keyNCSI, d.Name, d.Num)
		} else {
			err = regSetString(registry.LOCAL_MACHINE, keyNCSI, d.Name, d.Str)
		}
		if err != nil {
			return err
		}
	}
	if err := deleteRefs(st.NCSIPolicy, st.Elevated); err != nil {
		return err
	}
	_, _ = psRun("Restart-Service NlaSvc -Force", 60*time.Second)
	return nil
}

func fixAppInit(r *Report, st *State) error {
	for _, v := range st.AppInit {
		if err := regSetDword(v.Root, v.Path, v.Name, 0); err != nil {
			return err
		}
	}
	return nil
}

func fixFwDefault(r *Report, st *State) error {
	_, err := psRun("Set-NetFirewallProfile -All -DefaultOutboundAction Allow -ErrorAction Stop", 60*time.Second)
	return err
}

func fixFwRules(r *Report, st *State) error {
	if len(st.FwRules) == 0 {
		return nil
	}
	var ids []string
	for _, b := range st.FwRules {
		ids = append(ids, psQuote(b.Id))
	}
	_, err := psRun("Disable-NetFirewallRule -Name "+strings.Join(ids, ",")+" -ErrorAction Stop", 90*time.Second)
	return err
}

func fixServices(r *Report, st *State) error {
	var errs []string
	for _, s := range st.DisabledSvcs {
		start := "auto"
		if s == "netprofm" || s == "WinHttpAutoProxySvc" {
			start = "demand"
		}
		if err := runHidden(30*time.Second, "sc.exe", "config", s, "start=", start); err != nil {
			errs = append(errs, s+"："+err.Error())
			continue
		}
		_ = runHidden(30*time.Second, "sc.exe", "start", s)
	}
	if len(errs) > 0 {
		return errors.New(strings.Join(errs, "；"))
	}
	return nil
}

func fixTime(r *Report, st *State) error {
	secs := int64(st.TimeOffset / time.Second)
	_, err := psRun(fmt.Sprintf("Set-Date -Date (Get-Date).AddSeconds(%d) -ErrorAction Stop | Out-Null", -secs), 30*time.Second)
	return err
}

func fixWinsock(r *Report, st *State) error {
	return runHidden(60*time.Second, filepath.Join(os.Getenv("SystemRoot"), `System32\netsh.exe`), "winsock", "reset")
}

// fixShaper：停掉并删除同行的 WinDivert 流量驱动，停用 NetLimiter 限速组件。
//   驱动可能仍被竞品进程占用 → stop 失败时 delete 仍会标记「下次重启删除」，文件删不掉就提示重启。
func fixShaper(r *Report, st *State) error {
	sc := filepath.Join(os.Getenv("SystemRoot"), `System32\sc.exe`)
	var errs []string
	left := false // 有没有删不干净、需要重启的

	for _, d := range st.ShaperDrivers {
		_ = runHidden(30*time.Second, sc, "stop", d.Service)
		if err := runHidden(30*time.Second, sc, "delete", d.Service); err != nil {
			errs = append(errs, d.Service+"：删服务失败（"+err.Error()+"）")
		} else {
			r.Linef("已停止并删除流量驱动服务「%s」", d.Service)
		}
		if d.SysPath != "" && fileExists(d.SysPath) {
			if p, e := windows.UTF16PtrFromString(d.SysPath); e == nil {
				_ = windows.SetFileAttributes(p, windows.FILE_ATTRIBUTE_NORMAL)
			}
			if err := os.Remove(d.SysPath); err != nil {
				left = true
				r.Linef("驱动文件暂时删不掉（仍被占用，重启后会自动清掉）：%s", d.SysPath)
			} else {
				r.Linef("已删除驱动文件 %s", d.SysPath)
			}
		}
	}

	for _, svc := range st.NetLimiterSvcs {
		_ = runHidden(30*time.Second, sc, "stop", svc)
		if err := runHidden(30*time.Second, sc, "config", svc, "start=", "disabled"); err != nil {
			errs = append(errs, svc+"：停用失败（"+err.Error()+"）")
		} else {
			r.Linef("已停止并禁用 NetLimiter 组件「%s」（限速规则随之失效）", svc)
			left = true // NetLimiter 驱动要重启才彻底卸载
		}
	}
	if st.NetLimiter && len(st.NetLimiterSvcs) == 0 {
		r.Linef("装了 NetLimiter 但没找到它的服务名，请到「控制面板 → 卸载程序」里把 NetLimiter 卸载")
	}

	if len(st.ShaperDrivers) > 0 || st.NetLimiter {
		fmt.Println("    注意：装这些驱动 / 限速软件的来源程序（如棱镜OS、猫头鹰等同行软件）如果不卸载，重启后可能再装一遍。")
		r.Linef("提示：同行软件（棱镜OS / 猫头鹰等）不卸载的话，流量驱动可能被重新装上——建议一并卸载")
	}
	if left {
		fmt.Println("    有组件要重启电脑后才彻底清除，请稍后重启。")
	}
	if len(errs) > 0 {
		return errors.New(strings.Join(errs, "；"))
	}
	return nil
}

func fileExists(p string) bool {
	_, err := os.Stat(p)
	return err == nil
}
