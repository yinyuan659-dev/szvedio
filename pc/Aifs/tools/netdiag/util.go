package main

import (
	"context"
	"encoding/base64"
	"encoding/binary"
	"encoding/json"
	"errors"
	"fmt"
	"net"
	"os/exec"
	"strings"
	"syscall"
	"time"
	"unicode/utf16"
	"unsafe"

	"golang.org/x/sys/windows/registry"
)

// ---------------- 报告 ----------------

const (
	lvNote = 1
	lvBad  = 2
)

type Finding struct {
	Level int
	Text  string
	Fix   string
}

type Report struct {
	buf      strings.Builder
	Findings []Finding
}

func newReport() *Report { return &Report{} }

func (r *Report) Text() string { return r.buf.String() }

// guardQuiet：守护模式（--guard）静默运行，不往控制台打印（没有控制台）。
var guardQuiet bool

func (r *Report) Section(title string) {
	fmt.Fprintf(&r.buf, "\r\n======== %s ========\r\n", title)
	if !guardQuiet {
		fmt.Printf("  · %s\n", title)
	}
}

func (r *Report) Linef(format string, a ...any) {
	fmt.Fprintf(&r.buf, format+"\r\n", a...)
}

func (r *Report) add(level int, fix, format string, a ...any) {
	s := fmt.Sprintf(format, a...)
	r.Findings = append(r.Findings, Finding{Level: level, Text: s, Fix: fix})
	r.Linef("[%s] %s", levelName(level), s)
	if !guardQuiet {
		fmt.Printf("      [%s] %s\n", levelName(level), s)
	}
}

func (r *Report) Bad(fix, format string, a ...any)  { r.add(lvBad, fix, format, a...) }
func (r *Report) Note(fix, format string, a ...any) { r.add(lvNote, fix, format, a...) }

func levelName(l int) string {
	if l == lvBad {
		return "问题"
	}
	return "注意"
}

// Summary 给后台列表看的「发现的问题」
func (r *Report) Summary(prefix string) string {
	var lines []string
	for _, f := range r.Findings {
		lines = append(lines, "["+levelName(f.Level)+"] "+f.Text)
	}
	s := prefix + strings.Join(lines, "\n")
	if len([]rune(s)) > 1900 {
		s = string([]rune(s)[:1900]) + "…"
	}
	return s
}

// ---------------- PowerShell ----------------

func psRun(script string, timeout time.Duration) (string, error) {
	full := "$ErrorActionPreference='SilentlyContinue';$ProgressPreference='SilentlyContinue';" +
		"[Console]::OutputEncoding=[System.Text.Encoding]::UTF8;" + script
	u := utf16.Encode([]rune(full))
	b := make([]byte, len(u)*2)
	for i, v := range u {
		binary.LittleEndian.PutUint16(b[i*2:], v)
	}
	ctx, cancel := context.WithTimeout(context.Background(), timeout)
	defer cancel()
	cmd := exec.CommandContext(ctx, "powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
		"-EncodedCommand", base64.StdEncoding.EncodeToString(b))
	cmd.SysProcAttr = &syscall.SysProcAttr{HideWindow: true}
	out, err := cmd.Output()
	s := strings.TrimSpace(strings.TrimPrefix(string(out), "\ufeff"))
	if errors.Is(ctx.Err(), context.DeadlineExceeded) {
		return s, fmt.Errorf("超时")
	}
	return s, err
}

func psJSON(script string, timeout time.Duration, v any) error {
	out, err := psRun(script, timeout)
	if out == "" {
		if err != nil {
			return err
		}
		return fmt.Errorf("没有输出")
	}
	if i := strings.IndexAny(out, "[{"); i > 0 {
		out = out[i:]
	}
	return json.Unmarshal([]byte(out), v)
}

func psQuote(s string) string { return "'" + strings.ReplaceAll(s, "'", "''") + "'" }

func runHidden(timeout time.Duration, name string, args ...string) error {
	ctx, cancel := context.WithTimeout(context.Background(), timeout)
	defer cancel()
	cmd := exec.CommandContext(ctx, name, args...)
	cmd.SysProcAttr = &syscall.SysProcAttr{HideWindow: true}
	return cmd.Run()
}

// ---------------- 注册表 ----------------

type regRef struct {
	Root registry.Key
	Path string
	Name string
}

func (v regRef) String() string { return rootName(v.Root) + `\` + v.Path + ` → ` + v.Name }

func rootName(k registry.Key) string {
	switch k {
	case registry.CURRENT_USER:
		return "HKCU"
	case registry.LOCAL_MACHINE:
		return "HKLM"
	}
	return "HK?"
}

func regOpen(root registry.Key, path string) (registry.Key, bool) {
	k, err := registry.OpenKey(root, path, registry.QUERY_VALUE|registry.ENUMERATE_SUB_KEYS)
	return k, err == nil
}

func regString(root registry.Key, path, name string) (string, bool) {
	k, ok := regOpen(root, path)
	if !ok {
		return "", false
	}
	defer k.Close()
	s, typ, err := k.GetStringValue(name)
	if err != nil {
		if ss, _, err2 := k.GetStringsValue(name); err2 == nil {
			return strings.Join(ss, ";"), true
		}
		return "", false
	}
	if typ == registry.EXPAND_SZ || strings.Contains(s, "%") {
		if e, err := registry.ExpandString(s); err == nil {
			s = e
		}
	}
	return s, true
}

func regInt(root registry.Key, path, name string) (uint64, bool) {
	k, ok := regOpen(root, path)
	if !ok {
		return 0, false
	}
	defer k.Close()
	v, _, err := k.GetIntegerValue(name)
	return v, err == nil
}

func regBinary(root registry.Key, path, name string) ([]byte, bool) {
	k, ok := regOpen(root, path)
	if !ok {
		return nil, false
	}
	defer k.Close()
	v, _, err := k.GetBinaryValue(name)
	return v, err == nil
}

func regHasValue(root registry.Key, path, name string) bool {
	k, ok := regOpen(root, path)
	if !ok {
		return false
	}
	defer k.Close()
	_, _, err := k.GetValue(name, nil)
	return err == nil || err == registry.ErrShortBuffer
}

// regAny 读任意类型值转成字符串（报告展示用）
func regAny(root registry.Key, path, name string) (string, bool) {
	if s, ok := regString(root, path, name); ok {
		return s, true
	}
	if v, ok := regInt(root, path, name); ok {
		return fmt.Sprint(v), true
	}
	if b, ok := regBinary(root, path, name); ok {
		return fmt.Sprintf("(二进制 %d 字节)", len(b)), true
	}
	return "", false
}

func regModTime(root registry.Key, path string) (time.Time, bool) {
	k, ok := regOpen(root, path)
	if !ok {
		return time.Time{}, false
	}
	defer k.Close()
	info, err := k.Stat()
	if err != nil {
		return time.Time{}, false
	}
	return info.ModTime(), true
}

func regSubKeys(root registry.Key, path string) []string {
	k, ok := regOpen(root, path)
	if !ok {
		return nil
	}
	defer k.Close()
	names, _ := k.ReadSubKeyNames(-1)
	return names
}

func regValueNames(root registry.Key, path string) []string {
	k, ok := regOpen(root, path)
	if !ok {
		return nil
	}
	defer k.Close()
	names, _ := k.ReadValueNames(-1)
	return names
}

func regDelete(v regRef) error {
	k, err := registry.OpenKey(v.Root, v.Path, registry.SET_VALUE)
	if err != nil {
		return err
	}
	defer k.Close()
	err = k.DeleteValue(v.Name)
	if errors.Is(err, registry.ErrNotExist) {
		return nil
	}
	return err
}

func regSetDword(root registry.Key, path, name string, val uint32) error {
	k, _, err := registry.CreateKey(root, path, registry.SET_VALUE)
	if err != nil {
		return err
	}
	defer k.Close()
	return k.SetDWordValue(name, val)
}

func regSetString(root registry.Key, path, name, val string) error {
	k, _, err := registry.CreateKey(root, path, registry.SET_VALUE)
	if err != nil {
		return err
	}
	defer k.Close()
	return k.SetStringValue(name, val)
}

// ---------------- 网络小工具 ----------------

func isLoopbackHost(h string) bool {
	h = strings.Trim(strings.ToLower(h), "[]")
	if h == "localhost" {
		return true
	}
	ip := net.ParseIP(h)
	return ip != nil && ip.IsLoopback()
}

var fakeIPNet = &net.IPNet{IP: net.IPv4(198, 18, 0, 0), Mask: net.CIDRMask(15, 32)}

// badAnswer：域名被解析到本机 / 0.0.0.0 / 内网 / 代理软件的 fake-ip 段
func badAnswer(ip net.IP) string {
	switch {
	case ip.IsLoopback():
		return "本机地址"
	case ip.IsUnspecified():
		return "0.0.0.0（被屏蔽）"
	case fakeIPNet.Contains(ip):
		return "198.18.x.x（代理 / 加速软件的 fake-ip）"
	case ip.IsPrivate():
		return "内网地址"
	}
	return ""
}

func tcpOpen(addr string, timeout time.Duration) error {
	c, err := net.DialTimeout("tcp", addr, timeout)
	if err == nil {
		c.Close()
	}
	return err
}

func le32(b []byte) uint32 { return binary.LittleEndian.Uint32(b) }

func unsafePointer(p *uint16) unsafe.Pointer { return unsafe.Pointer(p) }

func truncate(s string, n int) string {
	r := []rune(s)
	if len(r) <= n {
		return s
	}
	return string(r[:n]) + "…"
}
