package main

import (
	"fmt"
	"net"
	"os"
	"path/filepath"
	"regexp"
	"sort"
	"strconv"
	"strings"
	"time"

	"golang.org/x/sys/windows"
	"golang.org/x/sys/windows/registry"
)

const (
	keyIS       = `Software\Microsoft\Windows\CurrentVersion\Internet Settings`
	keyConn     = keyIS + `\Connections`
	keyISPolicy = `Software\Policies\Microsoft\Windows\CurrentVersion\Internet Settings`
	keyIECP     = `Software\Policies\Microsoft\Internet Explorer\Control Panel`
	keyTcpip    = `SYSTEM\CurrentControlSet\Services\Tcpip\Parameters`
	keyNCSI     = `SYSTEM\CurrentControlSet\Services\NlaSvc\Parameters\Internet`
	keyNCSIPol  = `SOFTWARE\Policies\Microsoft\Windows\NetworkConnectivityStatusIndicator`
	keyWinsock  = `SYSTEM\CurrentControlSet\Services\WinSock2\Parameters`
)

var ourDomains = []string{"api.jinfenghuang.vip", "ws.jinfenghuang.vip", "dl.jinfenghuang.vip"}

type listener struct {
	Addr string
	Port int
	Pid  int
	Name string
	Path string
}

type adapterCfg struct {
	Idx  int
	Desc string
	Guid string
	Dhcp bool
	IP   []string
	GW   []string
	DNS  []string
}

type fwRule struct {
	Id      string
	Name    string
	Group   string
	Program string
	Remote  string
	Port    string
	Proto   string
}

// State 诊断时收集、修复时要用的数据
type State struct {
	Elevated     bool
	Listeners    []listener
	ProxyConns   []string // 开了代理 / PAC 的连接名（"" = 局域网默认连接）
	ProxyBroken  bool
	MachineProxy bool
	PolicyValues []regRef
	SecProto     []regRef
	EnvValues    []regRef
	HostsPath    string
	HostsDBPath  bool
	DNSReset     map[int]string
	NRPTKeys     []regRef
	NCSIChanged  bool
	NCSIPolicy   []regRef
	AppInit      []regRef
	FwDefaultOut bool
	FwRules      []fwRule
	DisabledSvcs []string
	TimeOffset   time.Duration
	Adapters     []adapterCfg
	DirectOK     bool
	ProxyServer  string
	// 同行在本机给我们限速的两样东西（checkShaper 收集，fixShaper 清除）
	ShaperDrivers  []shaperDrv // 竞品的 WinDivert 之类包驱动（排除我方 zjc_worker）
	NetLimiter     bool        // 装了 NetLimiter（Locktime）限速软件
	NetLimiterSvcs []string    // NetLimiter 的服务 / 驱动名（停掉它们限速就失效）
}

// ---------------- 基本信息 ----------------

func checkSystemInfo(r *Report, st *State) {
	r.Section("系统信息")
	cv := `SOFTWARE\Microsoft\Windows NT\CurrentVersion`
	name, _ := regString(registry.LOCAL_MACHINE, cv, "ProductName")
	disp, _ := regString(registry.LOCAL_MACHINE, cv, "DisplayVersion")
	build, _ := regString(registry.LOCAL_MACHINE, cv, "CurrentBuild")
	ubr, _ := regInt(registry.LOCAL_MACHINE, cv, "UBR")
	r.Linef("系统：%s %s（内部版本 %s.%d）", name, disp, build, ubr)
	if v, ok := regInt(registry.CURRENT_USER, `Software\Aifs\Net`, "useSystemProxy"); ok {
		mode := "直连（不走系统代理）"
		if v != 0 {
			mode = "走系统代理"
		}
		r.Linef("金凤凰 PC 端当前联网方式：%s", mode)
	} else {
		r.Linef("金凤凰 PC 端联网方式：未记录（8.8.5 以前的版本 = 跟随系统代理）")
	}
}

// ---------------- 本机监听端口 ----------------

const psListeners = `$r = @(Get-NetTCPConnection -State Listen | % { $p = Get-Process -Id $_.OwningProcess; ` +
	`[pscustomobject]@{Addr=[string]$_.LocalAddress; Port=[int]$_.LocalPort; Pid=[int]$_.OwningProcess; Name=[string]$p.ProcessName; Path=[string]$p.Path} }); ` +
	`ConvertTo-Json -Compress -Depth 3 -InputObject $r`

func gatherListenersQuiet(st *State) {
	_ = psJSON(psListeners, 40*time.Second, &st.Listeners)
}

func gatherListeners(r *Report, st *State) {
	r.Section("本机监听端口（代理程序一般监听 127.0.0.1）")
	if err := psJSON(psListeners, 40*time.Second, &st.Listeners); err != nil {
		r.Linef("读取失败：%v", err)
		return
	}
	sort.Slice(st.Listeners, func(i, j int) bool { return st.Listeners[i].Port < st.Listeners[j].Port })
	seen := map[string]bool{}
	for _, l := range st.Listeners {
		if !(strings.HasPrefix(l.Addr, "127.") || l.Addr == "::1") {
			continue
		}
		k := fmt.Sprintf("%s:%d", l.Addr, l.Port)
		if seen[k] {
			continue
		}
		seen[k] = true
		r.Linef("  %-22s 进程 %s（PID %d）%s", k, l.Name, l.Pid, l.Path)
	}
}

func (st *State) listenerOn(port int) *listener {
	for i := range st.Listeners {
		l := &st.Listeners[i]
		if l.Port == port && (strings.HasPrefix(l.Addr, "127.") || l.Addr == "0.0.0.0" || l.Addr == "::" || l.Addr == "::1") {
			return l
		}
	}
	return nil
}

// ---------------- 系统代理（WinINET：浏览器和绝大多数软件用这个） ----------------

type proxyEP struct {
	Scheme string
	Host   string
	Port   int
}

func (p proxyEP) Addr() string { return net.JoinHostPort(p.Host, strconv.Itoa(p.Port)) }

func parseProxyServer(s string) []proxyEP {
	var out []proxyEP
	for _, part := range strings.Split(s, ";") {
		part = strings.TrimSpace(part)
		if part == "" {
			continue
		}
		scheme := "http"
		if i := strings.Index(part, "="); i >= 0 {
			scheme = strings.ToLower(strings.TrimSpace(part[:i]))
			part = strings.TrimSpace(part[i+1:])
		}
		if i := strings.Index(part, "://"); i >= 0 {
			part = part[i+3:]
		}
		host, portStr, err := net.SplitHostPort(part)
		if err != nil {
			host, portStr = part, "80"
		}
		port, _ := strconv.Atoi(portStr)
		out = append(out, proxyEP{Scheme: scheme, Host: host, Port: port})
	}
	return out
}

type connBlob struct {
	Flags  uint32
	Proxy  string
	Bypass string
	PAC    string
}

// DefaultConnectionSettings / 拨号连接 / WinHttpSettings 都是这个格式：
// [0]版本 [4]计数 [8]标志(1直连 2代理 4PAC 8自动检测) [12]长度+代理 长度+例外 长度+PAC地址
func parseConnBlob(b []byte) (connBlob, bool) {
	var c connBlob
	if len(b) < 16 {
		return c, false
	}
	c.Flags = le32(b[8:])
	off := 12
	read := func() string {
		if off+4 > len(b) {
			return ""
		}
		n := int(le32(b[off:]))
		off += 4
		if n < 0 || off+n > len(b) {
			off = len(b)
			return ""
		}
		s := string(b[off : off+n])
		off += n
		return strings.TrimRight(s, "\x00")
	}
	c.Proxy = read()
	c.Bypass = read()
	c.PAC = read()
	return c, true
}

func checkWinInetProxy(r *Report, st *State) {
	r.Section("系统代理（浏览器和大部分软件走这个）")
	root := registry.CURRENT_USER
	enable, _ := regInt(root, keyIS, "ProxyEnable")
	server, _ := regString(root, keyIS, "ProxyServer")
	pac, _ := regString(root, keyIS, "AutoConfigURL")
	override, _ := regString(root, keyIS, "ProxyOverride")
	r.Linef("ProxyEnable=%d  ProxyServer=%s  AutoConfigURL=%s", enable, orDash(server), orDash(pac))
	r.Linef("ProxyOverride=%s", orDash(override))
	if t, ok := regModTime(root, keyIS); ok {
		r.Linef("代理设置最后修改时间：%s", t.Local().Format("2006-01-02 15:04:05"))
	}
	if t, ok := regModTime(root, keyConn); ok {
		r.Linef("连接设置最后修改时间：%s", t.Local().Format("2006-01-02 15:04:05"))
	}

	for _, name := range regValueNames(root, keyConn) {
		if strings.EqualFold(name, "SavedLegacySettings") {
			continue
		}
		b, ok := regBinary(root, keyConn, name)
		if !ok {
			continue
		}
		c, ok := parseConnBlob(b)
		if !ok {
			continue
		}
		label := name
		if strings.EqualFold(name, "DefaultConnectionSettings") {
			label = "局域网（默认）"
		}
		pacShown := orDash(c.PAC)
		if c.PAC != "" && c.Flags&4 == 0 {
			pacShown += "（未启用）"
		}
		r.Linef("连接「%s」：标志=%d 代理=%s PAC=%s 自动检测=%s", label, c.Flags, orDash(c.Proxy), pacShown, yesNo(c.Flags&8 != 0))
		if c.Flags&(2|4) != 0 {
			conn := name
			if strings.EqualFold(name, "DefaultConnectionSettings") {
				conn = ""
			}
			st.ProxyConns = append(st.ProxyConns, conn)
		}
		if strings.EqualFold(name, "DefaultConnectionSettings") {
			if c.Flags&2 != 0 && c.Proxy != "" {
				server = c.Proxy
				enable = 1
			}
			if c.Flags&4 != 0 && c.PAC != "" {
				pac = c.PAC
			}
		}
	}

	if enable == 1 && server != "" {
		st.ProxyServer = server
		if len(st.ProxyConns) == 0 {
			st.ProxyConns = append(st.ProxyConns, "")
		}
		for _, ep := range parseProxyServer(server) {
			checkProxyEndpoint(r, st, ep)
		}
	}
	if pac != "" {
		if len(st.ProxyConns) == 0 {
			st.ProxyConns = append(st.ProxyConns, "")
		}
		checkPAC(r, st, pac)
	}
	if enable != 1 && pac == "" {
		r.Linef("系统代理：未开启（正常）")
	}

	if v, ok := regInt(root, keyIS, "GlobalUserOffline"); ok && v == 1 {
		r.Bad("offline", "IE / 系统「脱机工作」被打开了：用系统联网组件的软件都会认为没网")
	}
	for _, ref := range []regRef{
		{registry.CURRENT_USER, keyIS, "SecureProtocols"},
		{registry.LOCAL_MACHINE, keyIS, "SecureProtocols"},
		{registry.CURRENT_USER, keyISPolicy, "SecureProtocols"},
		{registry.LOCAL_MACHINE, keyISPolicy, "SecureProtocols"},
	} {
		if v, ok := regInt(ref.Root, ref.Path, ref.Name); ok {
			r.Linef("%s = 0x%X", ref, v)
			if v&0x800 == 0 {
				st.SecProto = append(st.SecProto, ref)
				r.Bad("secproto", "系统 HTTPS 协议被关掉了 TLS 1.2（%s = 0x%X）：几乎所有网站 / 软件的 HTTPS 都会连不上", ref, v)
			}
		}
	}
}

func checkProxyEndpoint(r *Report, st *State, ep proxyEP) {
	what := fmt.Sprintf("系统代理 %s（%s）", ep.Addr(), ep.Scheme)
	if isLoopbackHost(ep.Host) {
		l := st.listenerOn(ep.Port)
		if l == nil && tcpOpen(ep.Addr(), 1500*time.Millisecond) != nil {
			st.ProxyBroken = true
			r.Bad("proxy", "%s 指向本机，但这个端口上没有任何程序在监听 → 所有走系统代理的软件都提示没网（ToDesk 是直连所以不受影响）。这是同行软件改代理的典型手法", what)
			return
		}
		if l != nil {
			sig := signatureOf(l.Path)
			r.Note("proxy", "%s 由本机程序 %s（%s）提供%s。如果不是您自己装的代理 / 加速软件，就是它把系统代理改了", what, l.Name, orDash(l.Path), sig)
		} else {
			r.Note("proxy", "%s 指向本机，端口能连上但查不到是哪个程序", what)
		}
		return
	}
	if err := tcpOpen(ep.Addr(), 3*time.Second); err != nil {
		st.ProxyBroken = true
		r.Bad("proxy", "%s 连不上（%s）→ 走系统代理的软件都没网", what, netErrText(err))
		return
	}
	r.Note("proxy", "%s 是外部代理服务器，能连上；如果不是您公司 / 自己设置的，建议关闭", what)
}

func signatureOf(path string) string {
	if path == "" {
		return ""
	}
	var sig struct {
		Status string
		Signer string
		Time   string
	}
	script := fmt.Sprintf(`$s = Get-AuthenticodeSignature -LiteralPath %s; $t = (Get-Item -LiteralPath %s).LastWriteTime.ToString('yyyy-MM-dd HH:mm'); `+
		`ConvertTo-Json -Compress -InputObject ([pscustomobject]@{Status=[string]$s.Status; Signer=[string]$s.SignerCertificate.Subject; Time=$t})`, psQuote(path), psQuote(path))
	if err := psJSON(script, 20*time.Second, &sig); err != nil {
		return ""
	}
	signer := "无数字签名"
	if sig.Status == "Valid" {
		signer = "签名：" + truncate(sig.Signer, 80)
	} else if sig.Signer != "" {
		signer = "签名无效：" + truncate(sig.Signer, 80)
	}
	return fmt.Sprintf("，%s，文件时间 %s", signer, sig.Time)
}

func checkPAC(r *Report, st *State, pac string) {
	body, err := fetchDirect(pac, 64*1024, 5*time.Second)
	if err != nil {
		st.ProxyBroken = true
		r.Bad("proxy", "系统设置了自动代理脚本（PAC）%s，但脚本打不开（%s）→ 走系统代理的软件都没网", pac, netErrText(err))
		return
	}
	r.Note("proxy", "系统设置了自动代理脚本（PAC）%s。如果不是您自己设置的，建议关闭", pac)
	r.Linef("PAC 脚本内容（前 1500 字）：\r\n%s", truncate(body, 1500))
}

// ---------------- 策略锁定 / 整机代理 ----------------

func checkProxyPolicies(r *Report, st *State) {
	r.Section("代理策略（组策略锁定 / 整机代理 / 浏览器策略）")
	found := false
	if v, ok := regInt(registry.LOCAL_MACHINE, keyISPolicy, "ProxySettingsPerUser"); ok && v == 0 {
		found = true
		st.PolicyValues = append(st.PolicyValues, regRef{registry.LOCAL_MACHINE, keyISPolicy, "ProxySettingsPerUser"})
		r.Bad("proxypolicy", "代理被设成「整台电脑统一设置」（ProxySettingsPerUser=0），用户自己改不了")
		en, _ := regInt(registry.LOCAL_MACHINE, keyIS, "ProxyEnable")
		srv, _ := regString(registry.LOCAL_MACHINE, keyIS, "ProxyServer")
		pac, _ := regString(registry.LOCAL_MACHINE, keyIS, "AutoConfigURL")
		r.Linef("整机代理：ProxyEnable=%d ProxyServer=%s AutoConfigURL=%s", en, orDash(srv), orDash(pac))
		if en == 1 || pac != "" {
			st.MachineProxy = true
			r.Bad("machineproxy", "整机代理开着：%s %s", orDash(srv), pac)
		}
	}
	type pv struct {
		root registry.Key
		path string
		name string
	}
	var list []pv
	for _, root := range []registry.Key{registry.CURRENT_USER, registry.LOCAL_MACHINE} {
		for _, n := range []string{"ProxyEnable", "ProxyServer", "AutoConfigURL", "ProxyOverride", "AutoDetect", "EnableAutoProxyResultCache"} {
			list = append(list, pv{root, keyISPolicy, n})
		}
		for _, n := range []string{"Proxy", "AutoConfig", "ConnectionsTab", "ConnectionSettings"} {
			list = append(list, pv{root, keyIECP, n})
		}
		for _, b := range []string{`SOFTWARE\Policies\Google\Chrome`, `SOFTWARE\Policies\Microsoft\Edge`, `SOFTWARE\Policies\Mozilla\Firefox`} {
			for _, n := range []string{"ProxyMode", "ProxyServer", "ProxyPacUrl", "ProxySettings", "ProxyServerMode", "ProxyBypassList"} {
				list = append(list, pv{root, b, n})
			}
		}
	}
	for _, p := range list {
		if v, ok := regAny(p.root, p.path, p.name); ok {
			found = true
			ref := regRef{p.root, p.path, p.name}
			st.PolicyValues = append(st.PolicyValues, ref)
			r.Bad("proxypolicy", "发现代理策略：%s = %s（常见于同行软件锁死代理设置）", ref, truncate(v, 120))
		}
	}
	if !found {
		r.Linef("没有代理策略（正常）")
	}
}

// ---------------- WinHTTP 代理（系统服务 / 部分软件用） ----------------

func checkWinHTTP(r *Report, st *State) {
	r.Section("WinHTTP 代理（系统服务和部分软件用）")
	set := false
	for _, p := range []string{`SOFTWARE\Microsoft\Windows\CurrentVersion\Internet Settings\Connections`,
		`SOFTWARE\WOW6432Node\Microsoft\Windows\CurrentVersion\Internet Settings\Connections`} {
		b, ok := regBinary(registry.LOCAL_MACHINE, p, "WinHttpSettings")
		if !ok {
			continue
		}
		c, ok := parseConnBlob(b)
		if !ok {
			continue
		}
		bits := "64位"
		if strings.Contains(p, "WOW6432Node") {
			bits = "32位"
		}
		if c.Flags&2 != 0 && c.Proxy != "" {
			set = true
			r.Bad("winhttp", "WinHTTP 代理（%s）被设成 %s（例外：%s）", bits, c.Proxy, orDash(c.Bypass))
		}
	}
	if !set {
		r.Linef("WinHTTP：直连（正常）")
	}
}

// ---------------- 环境变量代理 ----------------

func checkEnvProxy(r *Report, st *State) {
	r.Section("环境变量代理")
	names := map[string]bool{"http_proxy": true, "https_proxy": true, "all_proxy": true, "ftp_proxy": true, "socks_proxy": true}
	found := false
	for _, loc := range []regRef{
		{registry.CURRENT_USER, `Environment`, ""},
		{registry.LOCAL_MACHINE, `SYSTEM\CurrentControlSet\Control\Session Manager\Environment`, ""},
	} {
		for _, n := range regValueNames(loc.Root, loc.Path) {
			if names[strings.ToLower(n)] {
				v, _ := regString(loc.Root, loc.Path, n)
				ref := regRef{loc.Root, loc.Path, n}
				st.EnvValues = append(st.EnvValues, ref)
				found = true
				r.Bad("env", "环境变量 %s = %s（不少软件会按它走代理）", ref, v)
			}
		}
	}
	if !found {
		r.Linef("没有代理环境变量（正常）")
	}
}

// ---------------- hosts ----------------

var hostsWatch = regexp.MustCompile(`(?i)jinfenghuang|msftconnecttest|msftncsi|baidu\.com|qq\.com|aliyun|alicdn|microsoft\.com|windowsupdate`)

func checkHosts(r *Report, st *State) {
	r.Section("hosts 文件")
	sysRoot := os.Getenv("SystemRoot")
	def := filepath.Join(sysRoot, `System32\drivers\etc`)
	dbPath := def
	if p, ok := regString(registry.LOCAL_MACHINE, keyTcpip, "DataBasePath"); ok && p != "" {
		dbPath = p
		if !strings.EqualFold(filepath.Clean(p), filepath.Clean(def)) {
			st.HostsDBPath = true
			r.Bad("hostsdb", "hosts 文件位置被改到了 %s（默认 %s）", p, def)
		}
	}
	st.HostsPath = filepath.Join(dbPath, "hosts")
	data, err := os.ReadFile(st.HostsPath)
	if err != nil {
		r.Linef("读取 %s 失败：%v", st.HostsPath, err)
		return
	}
	if p, err := windows.UTF16PtrFromString(st.HostsPath); err == nil {
		if a, err := windows.GetFileAttributes(p); err == nil && a&(windows.FILE_ATTRIBUTE_READONLY|windows.FILE_ATTRIBUTE_HIDDEN|windows.FILE_ATTRIBUTE_SYSTEM) != 0 {
			r.Note("hosts", "hosts 文件被设成了只读 / 隐藏 / 系统属性（常见于软件锁定 hosts）")
		}
	}
	if fi, err := os.Stat(st.HostsPath); err == nil {
		r.Linef("hosts：%s  大小 %d 字节  修改时间 %s", st.HostsPath, fi.Size(), fi.ModTime().Format("2006-01-02 15:04:05"))
	}
	var entries, watched []string
	for _, line := range strings.Split(strings.ReplaceAll(string(data), "\r", ""), "\n") {
		if i := strings.Index(line, "#"); i >= 0 {
			line = line[:i]
		}
		f := strings.Fields(line)
		if len(f) < 2 {
			continue
		}
		allLocal := true
		for _, h := range f[1:] {
			if !strings.EqualFold(h, "localhost") {
				allLocal = false
			}
		}
		if allLocal {
			continue
		}
		e := strings.Join(f, " ")
		entries = append(entries, e)
		if hostsWatch.MatchString(e) {
			watched = append(watched, e)
		}
	}
	for i, e := range entries {
		if i >= 200 {
			r.Linef("  ……共 %d 条", len(entries))
			break
		}
		r.Linef("  %s", e)
	}
	switch {
	case len(watched) > 0:
		r.Bad("hosts", "hosts 里改了常用 / 我们的域名：%s", truncate(strings.Join(watched, "；"), 300))
	case len(entries) > 0:
		r.Note("hosts", "hosts 里有 %d 条非默认条目（多数是软件屏蔽自己的激活 / 更新，核对一下）", len(entries))
	default:
		r.Linef("hosts：只有默认内容（正常）")
	}
}

// ---------------- 网卡 / DNS ----------------

var publicDNS = map[string]bool{"223.5.5.5": true, "223.6.6.6": true, "114.114.114.114": true, "114.114.115.115": true,
	"119.29.29.29": true, "182.254.116.116": true, "180.76.76.76": true, "8.8.8.8": true, "8.8.4.4": true, "1.1.1.1": true,
	"1.0.0.1": true, "9.9.9.9": true, "208.67.222.222": true, "208.67.220.220": true, "101.226.4.6": true, "218.30.118.6": true,
	"117.50.10.10": true, "52.80.52.52": true, "180.184.1.1": true, "180.184.2.2": true}

func checkAdaptersDNS(r *Report, st *State) {
	r.Section("网卡和 DNS")
	script := `$r = @(Get-CimInstance Win32_NetworkAdapterConfiguration -Filter 'IPEnabled=True' | % { ` +
		`[pscustomobject]@{Idx=[int]$_.InterfaceIndex; Desc=[string]$_.Description; Guid=[string]$_.SettingID; Dhcp=[bool]$_.DHCPEnabled; ` +
		`IP=@($_.IPAddress | ? {$_}); GW=@($_.DefaultIPGateway | ? {$_}); DNS=@($_.DNSServerSearchOrder | ? {$_})} }); ` +
		`ConvertTo-Json -Compress -Depth 3 -InputObject $r`
	if err := psJSON(script, 40*time.Second, &st.Adapters); err != nil {
		r.Linef("读取网卡失败：%v", err)
		return
	}
	st.DNSReset = map[int]string{}
	for _, a := range st.Adapters {
		ifKey := keyTcpip + `\Interfaces\` + a.Guid
		static, _ := regString(registry.LOCAL_MACHINE, ifKey, "NameServer")
		static = strings.TrimSpace(static)
		mode := "自动获取"
		if static != "" {
			mode = "手动指定"
		}
		r.Linef("网卡 %s（#%d）IP=%s 网关=%s DHCP=%s DNS=%s（%s）", a.Desc, a.Idx, strings.Join(a.IP, ","),
			orDash(strings.Join(a.GW, ",")), yesNo(a.Dhcp), orDash(strings.Join(a.DNS, ",")), mode)
		for _, d := range a.DNS {
			ip := net.ParseIP(d)
			if ip != nil && ip.IsLoopback() {
				st.DNSReset[a.Idx] = a.Desc
				l := st.listenerOn(53)
				who := "本机没有程序在 53 端口监听 → 域名全部解析不了"
				if l != nil {
					who = "由本机程序 " + l.Name + "（" + l.Path + "）接管"
				}
				r.Bad("dns", "网卡「%s」的 DNS 被改成本机 %s，%s", a.Desc, d, who)
			}
		}
		// ⭐ 静态 IP（DHCP 关，常见于网吧无盘机）：DNS 必须能解析我们的域名，否则全机解析
		//   （含切换账号重新登录）全部失败。当前 DNS 为空 / 被改 / 解析不了，且公共 DNS 能解析
		//   → 排进 DNSReset，fixDNS 会写入公共 DNS 自愈（既修好之前被误清空的机器，也修被劫持的）。
		if !a.Dhcp && st.DNSReset[a.Idx] == "" {
			dnsWorks := false
			for _, d := range a.DNS {
				if ips, err := dnsQueryA(net.JoinHostPort(d, "53"), ourDomains[0]); err == nil {
					for _, got := range ips {
						if badAnswer(got) == "" {
							dnsWorks = true
							break
						}
					}
				}
				if dnsWorks {
					break
				}
			}
			cur := orDash(strings.Join(a.DNS, ","))
			if dnsWorks {
				// 当前 DNS 能正常解析我们的域名，保持不动（哪怕不是公共 DNS 名单里的）
				if len(a.DNS) > 0 {
					r.Linef("网卡「%s」DNS %s 能正常解析我们的域名，保持不动", a.Desc, cur)
				}
			} else if ips, err := lookupPublic(ourDomains[0]); err == nil && len(ips) > 0 {
				// 当前 DNS 为空或解析不了，且公共 DNS 能解析（说明网通、只是 DNS 不对）→ 修；
				//   公共 DNS 也不通就是真没网，别乱写。
				st.DNSReset[a.Idx] = a.Desc
				r.Bad("dns", "网卡「%s」是静态 IP，当前 DNS（%s）解析不了我们的域名、公共 DNS 能解析 → 将设为公共 DNS 223.5.5.5 / 119.29.29.29", a.Desc, cur)
			}
		}
	}
}

func checkResolution(r *Report, st *State) {
	r.Section("域名解析（系统 DNS 对比公共 DNS 223.5.5.5）")
	domains := append(append([]string{}, ourDomains...), "www.baidu.com", "www.msftconnecttest.com")
	sysFail, allFail := 0, 0
	for _, d := range domains {
		sysIPs, sysErr := lookupSystem(d)
		pubIPs, pubErr := lookupPublic(d)
		r.Linef("  %-26s 系统：%s   公共：%s", d, ipsOrErr(sysIPs, sysErr), ipsOrErr(pubIPs, pubErr))
		if sysErr != nil && pubErr == nil {
			sysFail++
			r.Bad("dns", "系统 DNS 解析不了 %s，公共 DNS 能解析（DNS 被改 / 被拦）", d)
			continue
		}
		if sysErr != nil && pubErr != nil {
			allFail++
			continue
		}
		for _, ip := range sysIPs {
			if why := badAnswer(ip); why != "" {
				fix := "dns"
				if hostsHas(st, d) {
					fix = "hosts"
				}
				r.Bad(fix, "%s 被解析到 %s（%s），正常应为 %s", d, ip, why, ipsOrErr(pubIPs, pubErr))
				break
			}
		}
	}
	if allFail == len(domains) {
		r.Bad("", "系统 DNS 和公共 DNS 全部解析失败：电脑本身没联网，或者 DNS（UDP 53）被整体拦截")
	}
	_ = sysFail
}

func hostsHas(st *State, domain string) bool {
	if st.HostsPath == "" {
		return false
	}
	b, err := os.ReadFile(st.HostsPath)
	return err == nil && strings.Contains(strings.ToLower(string(b)), strings.ToLower(domain))
}

func ipsOrErr(ips []net.IP, err error) string {
	if err != nil {
		return "失败(" + netErrText(err) + ")"
	}
	var s []string
	for _, ip := range ips {
		s = append(s, ip.String())
	}
	return strings.Join(s, ",")
}

func checkNRPT(r *Report, st *State) {
	r.Section("DNS 策略表（NRPT，可把指定域名强制交给某个 DNS）")
	found := false
	for _, base := range []string{`SOFTWARE\Policies\Microsoft\Windows NT\DNSClient\DnsPolicyConfig`,
		`SYSTEM\CurrentControlSet\Services\Dnscache\Parameters\DnsPolicyConfig`} {
		for _, sub := range regSubKeys(registry.LOCAL_MACHINE, base) {
			p := base + `\` + sub
			name, _ := regString(registry.LOCAL_MACHINE, p, "Name")
			srv, _ := regString(registry.LOCAL_MACHINE, p, "GenericDNSServers")
			found = true
			st.NRPTKeys = append(st.NRPTKeys, regRef{registry.LOCAL_MACHINE, base, sub})
			r.Bad("nrpt", "DNS 策略：域名 %s 被指定走 DNS %s（HKLM\\%s）", orDash(name), orDash(srv), p)
		}
	}
	if !found {
		r.Linef("没有 DNS 策略（正常）")
	}
}

// ---------------- 网络相关系统服务 ----------------

var netServices = []struct{ Name, Desc string }{
	{"Dhcp", "DHCP 客户端（自动获取 IP）"}, {"Dnscache", "DNS 客户端"}, {"NlaSvc", "网络位置感知（判断有没有网）"},
	{"netprofm", "网络列表服务"}, {"nsi", "网络存储接口"}, {"BFE", "基础筛选引擎"}, {"WinHttpAutoProxySvc", "WinHTTP 自动代理"},
}

func checkServices(r *Report, st *State) {
	r.Section("网络相关系统服务")
	var status []struct {
		Name   string
		Status string
	}
	names := []string{}
	for _, s := range netServices {
		names = append(names, psQuote(s.Name))
	}
	_ = psJSON(`$r = @(Get-Service -Name `+strings.Join(names, ",")+` | % { [pscustomobject]@{Name=[string]$_.Name; Status=[string]$_.Status} }); `+
		`ConvertTo-Json -Compress -InputObject $r`, 20*time.Second, &status)
	running := map[string]string{}
	for _, s := range status {
		running[strings.ToLower(s.Name)] = s.Status
	}
	for _, s := range netServices {
		start, _ := regInt(registry.LOCAL_MACHINE, `SYSTEM\CurrentControlSet\Services\`+s.Name, "Start")
		stat := running[strings.ToLower(s.Name)]
		r.Linef("  %-20s %s 启动类型=%d 状态=%s", s.Name, s.Desc, start, orDash(stat))
		if start == 4 {
			st.DisabledSvcs = append(st.DisabledSvcs, s.Name)
			r.Bad("svc", "系统服务「%s」%s 被禁用了", s.Name, s.Desc)
		}
	}
}

// ---------------- NCSI（Windows 判断「有没有 Internet」，不少软件据此提示无网） ----------------

var ncsiDefaults = []struct {
	Name string
	Str  string
	Num  uint32
}{
	{"EnableActiveProbing", "", 1},
	{"ActiveWebProbeHost", "www.msftconnecttest.com", 0},
	{"ActiveWebProbePath", "connecttest.txt", 0},
	{"ActiveWebProbeContent", "Microsoft Connect Test", 0},
	{"ActiveDnsProbeHost", "dns.msftncsi.com", 0},
	{"ActiveDnsProbeContent", "131.107.255.255", 0},
}

func checkNCSI(r *Report, st *State) {
	r.Section("Windows 联网检测（NCSI：网络图标显示「无 Internet」的依据）")
	for _, d := range ncsiDefaults {
		if d.Str == "" {
			v, ok := regInt(registry.LOCAL_MACHINE, keyNCSI, d.Name)
			if ok && uint32(v) != d.Num {
				st.NCSIChanged = true
				r.Bad("ncsi", "联网检测被改：%s = %d（默认 %d）→ Windows 会一直显示没网，很多软件跟着提示无网", d.Name, v, d.Num)
			}
			continue
		}
		v, ok := regString(registry.LOCAL_MACHINE, keyNCSI, d.Name)
		if ok && !strings.EqualFold(v, d.Str) {
			st.NCSIChanged = true
			r.Bad("ncsi", "联网检测被改：%s = %s（默认 %s）", d.Name, v, d.Str)
		}
	}
	for _, n := range regValueNames(registry.LOCAL_MACHINE, keyNCSIPol) {
		v, ok := regAny(registry.LOCAL_MACHINE, keyNCSIPol, n)
		if n == "" || !ok || v == "" {
			continue
		}
		st.NCSIPolicy = append(st.NCSIPolicy, regRef{registry.LOCAL_MACHINE, keyNCSIPol, n})
		r.Bad("ncsi", "联网检测策略：%s = %s", n, v)
	}
	var prof []struct {
		Name  string
		Alias string
		V4    string
	}
	_ = psJSON(`$r = @(Get-NetConnectionProfile | % { [pscustomobject]@{Name=[string]$_.Name; Alias=[string]$_.InterfaceAlias; V4=[string]$_.IPv4Connectivity} }); `+
		`ConvertTo-Json -Compress -InputObject $r`, 20*time.Second, &prof)
	internet := false
	for _, p := range prof {
		r.Linef("  网络「%s」网卡 %s：IPv4 = %s", p.Name, p.Alias, p.V4)
		if p.V4 == "Internet" {
			internet = true
		}
	}
	if len(prof) > 0 && !internet {
		r.Note("ncsi", "Windows 当前认为没有 Internet（网络图标带地球 / 叹号），会让不少软件直接提示无网")
	}
}

// ---------------- Winsock LSP / AppInit ----------------

var goodLSP = map[string]bool{"mswsock.dll": true, "rsvpsp.dll": true, "wshbth.dll": true, "hvsocket.dll": true,
	"wshqos.dll": true, "vsocklib.dll": true, "wshhyperv.dll": true, "wshrm.dll": true, "wshtcpip.dll": true}
var goodNSP = map[string]bool{"napinsp.dll": true, "pnrpnsp.dll": true, "wshbth.dll": true, "nlansp_c.dll": true,
	"mswsock.dll": true, "winrnr.dll": true, "mdnsnsp.dll": true}

func inSystemDir(p string) bool {
	sr := strings.ToLower(os.Getenv("SystemRoot"))
	lp := strings.ToLower(p)
	return strings.HasPrefix(lp, sr+`\system32\`) || strings.HasPrefix(lp, sr+`\syswow64\`)
}

func checkWinsock(r *Report, st *State) {
	r.Section("Winsock（所有软件联网的底层，LSP 注入可拦截全部软件）")
	bad := 0
	for _, cat := range []string{`Protocol_Catalog9\Catalog_Entries`, `Protocol_Catalog9\Catalog_Entries64`} {
		base := keyWinsock + `\` + cat
		seen := map[string]bool{}
		for _, sub := range regSubKeys(registry.LOCAL_MACHINE, base) {
			b, ok := regBinary(registry.LOCAL_MACHINE, base+`\`+sub, "PackedCatalogItem")
			if !ok || len(b) < 8 {
				continue
			}
			n := 0
			for n < len(b) && n < 260 && b[n] != 0 {
				n++
			}
			dll, err := registry.ExpandString(string(b[:n]))
			if err != nil {
				dll = string(b[:n])
			}
			if seen[strings.ToLower(dll)] {
				continue
			}
			seen[strings.ToLower(dll)] = true
			base := strings.ToLower(filepath.Base(dll))
			switch {
			case !inSystemDir(dll):
				bad++
				r.Bad("winsock", "Winsock 里有第三方 LSP：%s（%s）", dll, cat)
			case !goodLSP[base]:
				r.Note("winsock", "Winsock 里有不常见的系统目录组件：%s", dll)
			default:
				r.Linef("  LSP：%s", dll)
			}
		}
	}
	for _, cat := range []string{`NameSpace_Catalog5\Catalog_Entries`, `NameSpace_Catalog5\Catalog_Entries64`} {
		base := keyWinsock + `\` + cat
		for _, sub := range regSubKeys(registry.LOCAL_MACHINE, base) {
			lib, ok := regString(registry.LOCAL_MACHINE, base+`\`+sub, "LibraryPath")
			if !ok {
				continue
			}
			name, _ := regString(registry.LOCAL_MACHINE, base+`\`+sub, "DisplayString")
			if !inSystemDir(lib) || !goodNSP[strings.ToLower(filepath.Base(lib))] {
				r.Note("winsock", "Winsock 名字解析组件：%s（%s）", lib, orDash(name))
			}
		}
	}
	if bad == 0 {
		r.Linef("Winsock：没有第三方 LSP（正常）")
	}
}

func checkAppInit(r *Report, st *State) {
	r.Section("AppInit_DLLs（往每个程序里注入 DLL）")
	found := false
	for _, p := range []string{`SOFTWARE\Microsoft\Windows NT\CurrentVersion\Windows`, `SOFTWARE\WOW6432Node\Microsoft\Windows NT\CurrentVersion\Windows`} {
		dlls, _ := regString(registry.LOCAL_MACHINE, p, "AppInit_DLLs")
		load, _ := regInt(registry.LOCAL_MACHINE, p, "LoadAppInit_DLLs")
		if strings.TrimSpace(dlls) != "" && load == 1 {
			found = true
			st.AppInit = append(st.AppInit, regRef{registry.LOCAL_MACHINE, p, "LoadAppInit_DLLs"})
			r.Bad("appinit", "AppInit_DLLs 开着：%s 会被注入到所有程序里（HKLM\\%s）", dlls, p)
		}
	}
	if !found {
		r.Linef("没有 AppInit 注入（正常）")
	}
}

// ---------------- 防火墙 ----------------

var fwWatch = regexp.MustCompile(`(?i)phoenix|aifs|jinfenghuang|金凤凰|健康|chrome|msedge|firefox|360se|qqbrowser|sogou|wechat|weixin|qq\.exe|svchost`)

func checkFirewall(r *Report, st *State) {
	r.Section("Windows 防火墙（出站拦截）")
	var res struct {
		Profiles []struct {
			Name    string
			Enabled string
			Out     string
		}
		Block []fwRule
		Allow []struct {
			Name    string
			Program string
		}
		AV []string
		FW []string
	}
	script := `$p = @(Get-NetFirewallProfile | % { [pscustomobject]@{Name=[string]$_.Name; Enabled=[string]$_.Enabled; Out=[string]$_.DefaultOutboundAction} }); ` +
		`$b = @(Get-NetFirewallRule -Direction Outbound -Action Block -Enabled True | % { $f = $_ | Get-NetFirewallApplicationFilter; $a = $_ | Get-NetFirewallAddressFilter; $pf = $_ | Get-NetFirewallPortFilter; ` +
		`[pscustomobject]@{Id=[string]$_.Name; Name=[string]$_.DisplayName; Group=[string]$_.Group; Program=[string]$f.Program; Remote=[string]($a.RemoteAddress -join ','); Port=[string]($pf.RemotePort -join ','); Proto=[string]$pf.Protocol} }); ` +
		`$al = @(); if ($p | ? { $_.Out -eq 'Block' -and $_.Enabled -eq 'True' }) { $al = @(Get-NetFirewallRule -Direction Outbound -Action Allow -Enabled True | ? { -not $_.Group } | % { $f = $_ | Get-NetFirewallApplicationFilter; [pscustomobject]@{Name=[string]$_.DisplayName; Program=[string]$f.Program} }) }; ` +
		`$av = @(Get-CimInstance -Namespace root/SecurityCenter2 -ClassName AntiVirusProduct | % { [string]$_.displayName }); ` +
		`$fw = @(Get-CimInstance -Namespace root/SecurityCenter2 -ClassName FirewallProduct | % { [string]$_.displayName }); ` +
		`ConvertTo-Json -Compress -Depth 4 -InputObject ([pscustomobject]@{Profiles=$p; Block=$b; Allow=$al; AV=$av; FW=$fw})`
	if err := psJSON(script, 90*time.Second, &res); err != nil {
		r.Linef("读取防火墙失败：%v", err)
		return
	}
	r.Linef("安全软件：%s   第三方防火墙：%s", orDash(strings.Join(res.AV, "、")), orDash(strings.Join(res.FW, "、")))
	anyOn := false
	for _, p := range res.Profiles {
		r.Linef("  配置文件 %s：启用=%s 出站默认=%s", p.Name, p.Enabled, p.Out)
		if p.Enabled == "True" {
			anyOn = true
		}
		if p.Enabled == "True" && p.Out == "Block" {
			st.FwDefaultOut = true
			r.Bad("fwdefault", "防火墙「%s」配置被改成「默认拦截所有出站连接」：只有单独放行的程序（比如 ToDesk）能上网，其它软件全部没网", p.Name)
		}
	}
	if st.FwDefaultOut {
		for _, a := range res.Allow {
			r.Linef("    被单独放行：%s  %s", a.Name, a.Program)
		}
	}
	if !anyOn && len(res.Block) > 0 {
		r.Linef("  Windows 防火墙全部关闭，下面的拦截规则不生效：")
	}
	for _, b := range res.Block {
		r.Linef("  出站拦截规则：%s  程序=%s 远程=%s 端口=%s 协议=%s 组=%s", b.Name, b.Program, b.Remote, b.Port, b.Proto, orDash(b.Group))
		if !anyOn {
			continue
		}
		all := (b.Program == "" || b.Program == "Any") && (b.Remote == "" || b.Remote == "Any") && (b.Port == "" || b.Port == "Any")
		custom := b.Group == ""
		switch {
		case all:
			st.FwRules = append(st.FwRules, b)
			r.Bad("fwrules", "防火墙规则「%s」拦截所有程序的所有出站连接", b.Name)
		case fwWatch.MatchString(b.Program + " " + b.Name):
			st.FwRules = append(st.FwRules, b)
			r.Bad("fwrules", "防火墙规则「%s」拦截了 %s 的出站连接", b.Name, orDash(b.Program))
		case custom:
			st.FwRules = append(st.FwRules, b)
			r.Note("fwrules", "自定义出站拦截规则「%s」（程序 %s，远程 %s）", b.Name, orDash(b.Program), orDash(b.Remote))
		}
	}
	if len(res.Block) == 0 && !st.FwDefaultOut {
		r.Linef("没有出站拦截（正常）")
	}
}

// ---------------- 路由 / 虚拟网卡 / 网卡过滤组件 ----------------

var virtualNIC = regexp.MustCompile(`(?i)tap-|tap adapter|wintun|wireguard|vpn|\btun\b|zerotier|openvpn|sangfor|easyconnect|leigod|雷神|迅游|加速|tunnel|npcap|meta|clash|sing-?box|v2ray`)

func checkRoutes(r *Report, st *State) {
	r.Section("路由 / 虚拟网卡 / 网卡过滤组件")
	var res struct {
		Adapters []struct {
			Idx    int
			Name   string
			Desc   string
			Status string
			Hw     bool
		}
		Routes []struct {
			Dst    string
			Hop    string
			Idx    int
			Alias  string
			Metric int
		}
		Bind []struct {
			Name string
			Comp string
			Id   string
		}
	}
	script := `$a = @(Get-NetAdapter | % { [pscustomobject]@{Idx=[int]$_.ifIndex; Name=[string]$_.Name; Desc=[string]$_.InterfaceDescription; Status=[string]$_.Status; Hw=[bool]$_.HardwareInterface} }); ` +
		`$rt = @(Get-NetRoute -AddressFamily IPv4 | ? { $_.DestinationPrefix -in @('0.0.0.0/0','0.0.0.0/1','128.0.0.0/1') } | % { $m = (Get-NetIPInterface -InterfaceIndex $_.InterfaceIndex -AddressFamily IPv4).InterfaceMetric; ` +
		`[pscustomobject]@{Dst=[string]$_.DestinationPrefix; Hop=[string]$_.NextHop; Idx=[int]$_.InterfaceIndex; Alias=[string]$_.InterfaceAlias; Metric=[int]$_.RouteMetric + [int]$m} }); ` +
		`$bd = @(Get-NetAdapterBinding | ? { $_.ComponentID -notlike 'ms_*' -and $_.Enabled } | % { [pscustomobject]@{Name=[string]$_.Name; Comp=[string]$_.DisplayName; Id=[string]$_.ComponentID} }); ` +
		`ConvertTo-Json -Compress -Depth 4 -InputObject ([pscustomobject]@{Adapters=$a; Routes=$rt; Bind=$bd})`
	if err := psJSON(script, 60*time.Second, &res); err != nil {
		r.Linef("读取失败：%v", err)
		return
	}
	descOf := map[int]string{}
	for _, a := range res.Adapters {
		descOf[a.Idx] = a.Desc
		r.Linef("  网卡 #%d %s（%s）状态=%s 物理网卡=%s", a.Idx, a.Name, a.Desc, a.Status, yesNo(a.Hw))
		if a.Status == "Up" && !a.Hw && virtualNIC.MatchString(a.Name+" "+a.Desc) {
			r.Note("", "有虚拟网卡在用：%s（%s），属于 VPN / 加速器 / 代理软件", a.Name, a.Desc)
		}
	}
	sort.Slice(res.Routes, func(i, j int) bool { return res.Routes[i].Metric < res.Routes[j].Metric })
	hasDefault := false
	for _, rt := range res.Routes {
		r.Linef("  路由 %s → %s 网卡 %s（%s）跃点 %d", rt.Dst, rt.Hop, rt.Alias, descOf[rt.Idx], rt.Metric)
		if rt.Dst == "0.0.0.0/0" {
			hasDefault = true
		} else {
			r.Note("", "有程序用 %s 路由接管了全部上网流量（网卡 %s / %s），常见于加速器、代理软件的 TUN 模式", rt.Dst, rt.Alias, descOf[rt.Idx])
		}
	}
	if len(res.Routes) > 0 && res.Routes[0].Dst == "0.0.0.0/0" && virtualNIC.MatchString(descOf[res.Routes[0].Idx]+" "+res.Routes[0].Alias) {
		r.Note("", "默认上网走的是虚拟网卡 %s（%s）", res.Routes[0].Alias, descOf[res.Routes[0].Idx])
	}
	if !hasDefault {
		r.Bad("", "没有默认网关：网线 / WiFi 没连上，或者网关被删了")
	}
	for _, b := range res.Bind {
		r.Linef("  网卡过滤组件：%s 上的 %s（%s）", b.Name, b.Comp, b.Id)
	}
	if len(res.Bind) > 0 {
		r.Note("", "网卡上装了 %d 个第三方过滤组件（加速器 / VPN / 抓包 / 安全软件），能拦截或改写所有流量，详见报告", len(res.Bind))
	}
}
