package main

import (
	"os"
	"path/filepath"
	"strings"

	"golang.org/x/sys/windows/registry"
)

// shaperDrv：一条「同行的流量操控内核驱动」记录（服务名 + .sys 文件路径）
type shaperDrv struct {
	Service string
	SysPath string
}

// checkShaper：查同行在**本机**给我们限速 / 丢包的两种手法（见 eys 取证 2026-08-30）：
//  1. 自己丢一个 WinDivert 之类的包驱动，在网络层拦我们进程的收发包限速；
//     竞品那条路径是 C:\ProgramData\Microsoft\Network\NetSvc\WinDivert64.sys（伪装成微软目录）。
//     我方 zjc_worker 也用 WinDivert（在 \zjc_worker\ 目录下），按路径放过。
//  2. 装 NetLimiter（Locktime），对我们的进程单独加限速 / 断流规则。
func checkShaper(r *Report, st *State) {
	r.Section("流量操控驱动 / 限速软件（同行在本机给我们限速的手法）")
	base := `SYSTEM\CurrentControlSet\Services`
	found := false

	for _, name := range regSubKeys(registry.LOCAL_MACHINE, base) {
		p := base + `\` + name
		img, ok := regString(registry.LOCAL_MACHINE, p, "ImagePath")
		if !ok || img == "" {
			continue
		}
		li := strings.ToLower(img)
		if !strings.Contains(li, "windivert") {
			continue
		}
		if strings.Contains(li, `\zjc_worker\`) {
			r.Linef("  （我方）服务 %s  %s", name, truncate(img, 200))
			continue
		}
		sys := sysPathFromImage(img)
		st.ShaperDrivers = append(st.ShaperDrivers, shaperDrv{Service: name, SysPath: sys})
		found = true
		r.Bad("shaper", "本机有同行的流量驱动「%s」（%s）：WinDivert 包驱动可在本机对我们的收发包限速 / 丢包，直播会忽快忽卡", name, truncate(sys, 120))
	}

	// NetLimiter（Locktime）：装了就能对指定进程限速，停掉它的服务 / 驱动限速即失效
	for _, svc := range []string{"nlsvc", "nlsvc5", "nlsvc4", "nlsvc3", "nldrv", "nfdrv"} {
		if _, ok := regString(registry.LOCAL_MACHINE, base+`\`+svc, "ImagePath"); ok {
			st.NetLimiterSvcs = append(st.NetLimiterSvcs, svc)
		}
	}
	nlDir := filepath.Join(os.Getenv("ProgramData"), `Locktime`)
	if len(st.NetLimiterSvcs) > 0 || dirExists(nlDir) {
		st.NetLimiter = true
		found = true
		r.Bad("shaper", "本机装了 NetLimiter（限速软件，目录 %s）：它能单独给我们的进程限速 / 断流，是同行常用的卡流量手法", nlDir)
	}

	if !found {
		r.Linef("  没有发现同行的流量驱动 / 限速软件（正常）")
	}
}

// sysPathFromImage：把服务 ImagePath（可能是 \??\C:\...\x.sys、%systemroot%\...、\SystemRoot\...）转成普通文件路径
func sysPathFromImage(img string) string {
	s := strings.TrimSpace(img)
	s = strings.Trim(s, `"`)
	s = strings.TrimPrefix(s, `\??\`)
	if strings.Contains(s, "%") {
		if e, err := registry.ExpandString(s); err == nil {
			s = e
		}
	}
	if strings.HasPrefix(strings.ToLower(s), `\systemroot\`) {
		s = filepath.Join(os.Getenv("SystemRoot"), s[len(`\systemroot\`):])
	}
	return s
}

func dirExists(p string) bool {
	fi, err := os.Stat(p)
	return err == nil && fi.IsDir()
}
