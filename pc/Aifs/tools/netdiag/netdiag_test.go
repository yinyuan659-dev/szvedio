package main

import (
	"net"
	"testing"
	"unsafe"
)

func TestWinInetStructLayout(t *testing.T) {
	if s := unsafe.Sizeof(perConnOption{}); s != 16 {
		t.Fatalf("INTERNET_PER_CONN_OPTIONW 应为 16 字节，实际 %d", s)
	}
	if s := unsafe.Sizeof(perConnOptionList{}); s != 32 {
		t.Fatalf("INTERNET_PER_CONN_OPTION_LISTW 应为 32 字节，实际 %d", s)
	}
}

func TestParseProxyServer(t *testing.T) {
	eps := parseProxyServer("127.0.0.1:10808")
	if len(eps) != 1 || eps[0].Host != "127.0.0.1" || eps[0].Port != 10808 || eps[0].Scheme != "http" {
		t.Fatalf("%+v", eps)
	}
	eps = parseProxyServer("http=127.0.0.1:7890;https=127.0.0.1:7891;socks=127.0.0.1:1080")
	if len(eps) != 3 || eps[1].Scheme != "https" || eps[1].Port != 7891 || eps[2].Scheme != "socks" {
		t.Fatalf("%+v", eps)
	}
	if u := proxyURLFor("http=127.0.0.1:7890;https=127.0.0.1:7891"); u == nil || u.Host != "127.0.0.1:7891" {
		t.Fatalf("%v", u)
	}
	if u := proxyURLFor("socks=127.0.0.1:1080"); u == nil || u.Scheme != "socks5" {
		t.Fatalf("%v", u)
	}
}

func blob(flags uint32, proxy, bypass, pac string) []byte {
	put := func(b []byte, v uint32) []byte { return append(b, byte(v), byte(v>>8), byte(v>>16), byte(v>>24)) }
	b := put(nil, 0x46)
	b = put(b, 7)
	b = put(b, flags)
	for _, s := range []string{proxy, bypass, pac} {
		b = put(b, uint32(len(s)))
		b = append(b, s...)
	}
	return append(b, make([]byte, 32)...)
}

func TestParseConnBlobAndDirect(t *testing.T) {
	b := blob(3|4, "127.0.0.1:10808", "<local>", "http://127.0.0.1:10811/pac")
	c, ok := parseConnBlob(b)
	if !ok || c.Flags != 7 || c.Proxy != "127.0.0.1:10808" || c.Bypass != "<local>" || c.PAC != "http://127.0.0.1:10811/pac" {
		t.Fatalf("%+v", c)
	}
	d := directBlob(b)
	if le32(d[8:]) != 1 || le32(d[4:]) != 8 || le32(b[8:]) != 7 {
		t.Fatalf("flags=%d counter=%d 原 flags=%d", le32(d[8:]), le32(d[4:]), le32(b[8:]))
	}
	if _, ok := parseConnBlob([]byte{1, 2}); ok {
		t.Fatal("短数据应失败")
	}
}

func TestBadAnswer(t *testing.T) {
	cases := map[string]bool{"127.0.0.1": true, "0.0.0.0": true, "198.18.0.5": true, "198.19.255.1": true,
		"192.168.1.2": true, "10.0.0.1": true, "116.62.108.92": false, "198.20.0.1": false}
	for ip, bad := range cases {
		if got := badAnswer(net.ParseIP(ip)) != ""; got != bad {
			t.Errorf("%s 期望 %v 实际 %v", ip, bad, got)
		}
	}
}

func TestSysPathFromImage(t *testing.T) {
	cases := map[string]string{
		`\??\C:\ProgramData\Microsoft\Network\NetSvc\WinDivert64.sys`: `C:\ProgramData\Microsoft\Network\NetSvc\WinDivert64.sys`,
		`"C:\ProgramData\zjc_worker\WinDivert64.sys"`:                 `C:\ProgramData\zjc_worker\WinDivert64.sys`,
		`C:\x\y.sys`: `C:\x\y.sys`,
	}
	for in, want := range cases {
		if got := sysPathFromImage(in); got != want {
			t.Errorf("sysPathFromImage(%q) = %q, 期望 %q", in, got, want)
		}
	}
}

func TestDNSQueryPublic(t *testing.T) {
	ips, err := lookupPublic("www.baidu.com")
	if err != nil || len(ips) == 0 {
		t.Skipf("公共 DNS 不通，跳过：%v", err)
	}
}
