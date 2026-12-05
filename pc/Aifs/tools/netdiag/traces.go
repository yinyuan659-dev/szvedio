package main

import (
	"fmt"
	"os"
	"path/filepath"
	"regexp"
	"sort"
	"strings"
	"time"
	"unicode/utf16"

	"golang.org/x/sys/windows/registry"
)

// 可疑痕迹：开机启动、近期新建的服务 / 计划任务、近期安装的软件、非微软根证书
func checkTraces(r *Report, st *State) {
	traceStartup(r)
	traceServices(r)
	traceTasks(r)
	traceInstalled(r)
	traceRootCerts(r)
}

func traceStartup(r *Report) {
	r.Section("开机启动项")
	for _, loc := range []regRef{
		{registry.CURRENT_USER, `Software\Microsoft\Windows\CurrentVersion\Run`, ""},
		{registry.CURRENT_USER, `Software\Microsoft\Windows\CurrentVersion\RunOnce`, ""},
		{registry.LOCAL_MACHINE, `SOFTWARE\Microsoft\Windows\CurrentVersion\Run`, ""},
		{registry.LOCAL_MACHINE, `SOFTWARE\Microsoft\Windows\CurrentVersion\RunOnce`, ""},
		{registry.LOCAL_MACHINE, `SOFTWARE\WOW6432Node\Microsoft\Windows\CurrentVersion\Run`, ""},
		{registry.LOCAL_MACHINE, `SOFTWARE\WOW6432Node\Microsoft\Windows\CurrentVersion\RunOnce`, ""},
	} {
		for _, n := range regValueNames(loc.Root, loc.Path) {
			v, _ := regString(loc.Root, loc.Path, n)
			r.Linef("  %s\\…\\%s  %s = %s", rootName(loc.Root), filepath.Base(loc.Path), n, truncate(v, 200))
		}
	}
	for _, dir := range []string{
		filepath.Join(os.Getenv("APPDATA"), `Microsoft\Windows\Start Menu\Programs\Startup`),
		filepath.Join(os.Getenv("ProgramData"), `Microsoft\Windows\Start Menu\Programs\StartUp`),
	} {
		ents, _ := os.ReadDir(dir)
		for _, e := range ents {
			if strings.EqualFold(e.Name(), "desktop.ini") {
				continue
			}
			r.Linef("  启动文件夹：%s", filepath.Join(dir, e.Name()))
		}
	}
}

func traceServices(r *Report) {
	r.Section("近 7 天新建 / 改动的服务和驱动")
	base := `SYSTEM\CurrentControlSet\Services`
	since := time.Now().AddDate(0, 0, -7)
	sysRoot := strings.ToLower(os.Getenv("SystemRoot"))
	winCount := 0
	type svc struct {
		t    time.Time
		line string
	}
	var list []svc
	for _, name := range regSubKeys(registry.LOCAL_MACHINE, base) {
		p := base + `\` + name
		t, ok := regModTime(registry.LOCAL_MACHINE, p)
		if !ok || t.Before(since) {
			continue
		}
		img, ok := regString(registry.LOCAL_MACHINE, p, "ImagePath")
		if !ok || img == "" {
			continue
		}
		li := strings.ToLower(img)
		if strings.Contains(li, sysRoot) || strings.HasPrefix(li, `system32\`) || strings.HasPrefix(li, `\systemroot\`) || strings.Contains(li, `%systemroot%`) {
			winCount++
			continue
		}
		disp, _ := regString(registry.LOCAL_MACHINE, p, "DisplayName")
		typ, _ := regInt(registry.LOCAL_MACHINE, p, "Type")
		kind := "服务"
		if typ == 1 || typ == 2 {
			kind = "驱动"
		}
		list = append(list, svc{t, fmt.Sprintf("  %s %s %s（%s）%s", t.Local().Format("01-02 15:04"), kind, name, truncate(disp, 60), truncate(img, 200))})
	}
	sort.Slice(list, func(i, j int) bool { return list[i].t.After(list[j].t) })
	for i, s := range list {
		if i >= 60 {
			break
		}
		r.Linef("%s", s.line)
	}
	r.Linef("  （另有 %d 个 Windows 目录下的服务近 7 天有改动，多为系统更新，未列出）", winCount)
}

var reCommand = regexp.MustCompile(`(?s)<Command>(.*?)</Command>`)
var reArgs = regexp.MustCompile(`(?s)<Arguments>(.*?)</Arguments>`)

func traceTasks(r *Report) {
	r.Section("近 7 天新建 / 改动的计划任务（非微软）")
	root := filepath.Join(os.Getenv("SystemRoot"), `System32\Tasks`)
	since := time.Now().AddDate(0, 0, -7)
	count, denied := 0, false
	_ = filepath.WalkDir(root, func(p string, d os.DirEntry, err error) error {
		if err != nil {
			denied = true
			return nil
		}
		if d.IsDir() {
			if strings.EqualFold(d.Name(), "Microsoft") {
				return filepath.SkipDir
			}
			return nil
		}
		info, err := d.Info()
		if err != nil || info.ModTime().Before(since) {
			return nil
		}
		b, err := os.ReadFile(p)
		if err != nil {
			return nil
		}
		xml := decodeMaybeUTF16(b)
		cmd, args := "", ""
		if m := reCommand.FindStringSubmatch(xml); m != nil {
			cmd = strings.TrimSpace(m[1])
		}
		if m := reArgs.FindStringSubmatch(xml); m != nil {
			args = strings.TrimSpace(m[1])
		}
		count++
		if count <= 60 {
			rel, _ := filepath.Rel(root, p)
			r.Linef("  %s %s  %s %s", info.ModTime().Format("01-02 15:04"), rel, truncate(cmd, 160), truncate(args, 160))
		}
		return nil
	})
	if denied && count == 0 {
		r.Linef("  （没有管理员权限，读不到计划任务）")
	} else if count == 0 {
		r.Linef("  没有")
	}
}

func decodeMaybeUTF16(b []byte) string {
	if len(b) >= 2 && b[0] == 0xFF && b[1] == 0xFE {
		u := make([]uint16, (len(b)-2)/2)
		for i := range u {
			u[i] = uint16(b[2+i*2]) | uint16(b[3+i*2])<<8
		}
		return string(utf16.Decode(u))
	}
	return string(b)
}

func traceInstalled(r *Report) {
	r.Section("近 30 天安装的软件")
	since := time.Now().AddDate(0, 0, -30)
	type app struct {
		t    time.Time
		line string
	}
	var list []app
	seen := map[string]bool{}
	for _, loc := range []regRef{
		{registry.LOCAL_MACHINE, `SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall`, ""},
		{registry.LOCAL_MACHINE, `SOFTWARE\WOW6432Node\Microsoft\Windows\CurrentVersion\Uninstall`, ""},
		{registry.CURRENT_USER, `Software\Microsoft\Windows\CurrentVersion\Uninstall`, ""},
	} {
		for _, sub := range regSubKeys(loc.Root, loc.Path) {
			p := loc.Path + `\` + sub
			name, ok := regString(loc.Root, p, "DisplayName")
			if !ok || name == "" || seen[name] {
				continue
			}
			var t time.Time
			if d, ok := regString(loc.Root, p, "InstallDate"); ok && len(d) == 8 {
				t, _ = time.ParseInLocation("20060102", d, time.Local)
			}
			if t.IsZero() {
				t, _ = regModTime(loc.Root, p)
			}
			if t.Before(since) {
				continue
			}
			seen[name] = true
			pub, _ := regString(loc.Root, p, "Publisher")
			dir, _ := regString(loc.Root, p, "InstallLocation")
			list = append(list, app{t, fmt.Sprintf("  %s %s  发布者：%s  位置：%s", t.Format("2006-01-02"), name, orDash(pub), orDash(dir))})
		}
	}
	sort.Slice(list, func(i, j int) bool { return list[i].t.After(list[j].t) })
	for i, a := range list {
		if i >= 60 {
			break
		}
		r.Linef("%s", a.line)
	}
	if len(list) == 0 {
		r.Linef("  没有")
	}
}

var certWatch = regexp.MustCompile(`(?i)proxy|mitm|fiddler|charles|clash|do_not_trust|dev-?sidecar|steam\+\+|watt|usbeam|fastgithub|代理|加速`)
var certAccel = regexp.MustCompile(`(?i)xunyou|leigod|uuyc|netease.*uu|qiyou|迅游|雷神|奇游`)

func traceRootCerts(r *Report) {
	r.Section("根证书（近 3 年新增的非微软根证书 + 用户自己装的根证书）")
	var certs []struct {
		Store     string
		Subject   string
		NotBefore string
		Thumb     string
	}
	script := `$lm = @(Get-ChildItem Cert:\LocalMachine\Root | ? { $_.NotBefore -gt (Get-Date).AddYears(-3) -and $_.Issuer -notmatch 'Microsoft' }); ` +
		`$cu = @(Get-ChildItem Cert:\CurrentUser\Root | ? { -not (Test-Path ('Cert:\LocalMachine\Root\' + $_.Thumbprint)) }); ` +
		`$r = @(@($lm | % { [pscustomobject]@{Store='整机'; Subject=[string]$_.Subject; NotBefore=$_.NotBefore.ToString('yyyy-MM-dd'); Thumb=[string]$_.Thumbprint} }) + ` +
		`@($cu | % { [pscustomobject]@{Store='当前用户'; Subject=[string]$_.Subject; NotBefore=$_.NotBefore.ToString('yyyy-MM-dd'); Thumb=[string]$_.Thumbprint} })); ` +
		`ConvertTo-Json -Compress -InputObject $r`
	if err := psJSON(script, 40*time.Second, &certs); err != nil {
		r.Linef("读取失败：%v", err)
		return
	}
	for _, c := range certs {
		r.Linef("  [%s] %s  生效 %s  指纹 %s", c.Store, truncate(c.Subject, 160), c.NotBefore, c.Thumb)
		if certWatch.MatchString(c.Subject) {
			r.Bad("", "可疑根证书：%s（%s），装了它的软件可以解密 / 篡改 HTTPS", truncate(c.Subject, 100), c.Store)
		} else if certAccel.MatchString(c.Subject) {
			r.Note("", "加速器装的根证书：%s（%s），它能拦截 / 改写 HTTPS", truncate(c.Subject, 100), c.Store)
		}
	}
	if len(certs) == 0 {
		r.Linef("  没有")
	}
}
