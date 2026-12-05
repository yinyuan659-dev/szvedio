package main

import (
	"bytes"
	"context"
	"crypto/tls"
	"crypto/x509"
	"encoding/binary"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"math/rand"
	"net"
	"net/http"
	"net/url"
	"strings"
	"sync"
	"time"
)

const uploadURL = "https://api.jinfenghuang.vip/api/netdiag/upload"

var publicDNSServers = []string{"223.5.5.5:53", "119.29.29.29:53"}

// ---------------- DNS ----------------

func lookupSystem(host string) ([]net.IP, error) {
	ctx, cancel := context.WithTimeout(context.Background(), 6*time.Second)
	defer cancel()
	addrs, err := net.DefaultResolver.LookupIPAddr(ctx, host)
	if err != nil {
		return nil, err
	}
	var out []net.IP
	for _, a := range addrs {
		if a.IP.To4() != nil {
			out = append(out, a.IP)
		}
	}
	if len(out) == 0 {
		for _, a := range addrs {
			out = append(out, a.IP)
		}
	}
	return out, nil
}

func lookupPublic(host string) ([]net.IP, error) {
	var lastErr error
	for _, s := range publicDNSServers {
		ips, err := dnsQueryA(s, host)
		if err == nil && len(ips) > 0 {
			return ips, nil
		}
		lastErr = err
	}
	if lastErr == nil {
		lastErr = errors.New("没有 A 记录")
	}
	return nil, lastErr
}

// dnsQueryA 直接发 UDP DNS 查询（绕开系统 DNS 和 hosts）
func dnsQueryA(server, host string) ([]net.IP, error) {
	id := uint16(rand.Intn(65535))
	q := make([]byte, 12, 512)
	binary.BigEndian.PutUint16(q[0:], id)
	binary.BigEndian.PutUint16(q[2:], 0x0100)
	binary.BigEndian.PutUint16(q[4:], 1)
	for _, label := range strings.Split(strings.TrimSuffix(host, "."), ".") {
		if len(label) == 0 || len(label) > 63 {
			return nil, errors.New("域名格式不对")
		}
		q = append(q, byte(len(label)))
		q = append(q, label...)
	}
	q = append(q, 0, 0, 1, 0, 1)

	c, err := net.DialTimeout("udp", server, 3*time.Second)
	if err != nil {
		return nil, err
	}
	defer c.Close()
	_ = c.SetDeadline(time.Now().Add(3 * time.Second))
	if _, err := c.Write(q); err != nil {
		return nil, err
	}
	buf := make([]byte, 1500)
	n, err := c.Read(buf)
	if err != nil {
		return nil, err
	}
	m := buf[:n]
	if len(m) < 12 || binary.BigEndian.Uint16(m[0:]) != id {
		return nil, errors.New("DNS 应答不对")
	}
	if rc := m[3] & 0x0F; rc != 0 {
		return nil, fmt.Errorf("DNS 返回错误码 %d", rc)
	}
	qd := int(binary.BigEndian.Uint16(m[4:]))
	an := int(binary.BigEndian.Uint16(m[6:]))
	off := 12
	skipName := func() bool {
		for off < len(m) {
			b := m[off]
			if b == 0 {
				off++
				return true
			}
			if b&0xC0 == 0xC0 {
				off += 2
				return off <= len(m)
			}
			off += 1 + int(b)
		}
		return false
	}
	for i := 0; i < qd; i++ {
		if !skipName() {
			return nil, errors.New("DNS 应答损坏")
		}
		off += 4
	}
	var ips []net.IP
	for i := 0; i < an; i++ {
		if !skipName() || off+10 > len(m) {
			break
		}
		typ := binary.BigEndian.Uint16(m[off:])
		rdlen := int(binary.BigEndian.Uint16(m[off+8:]))
		off += 10
		if off+rdlen > len(m) {
			break
		}
		if typ == 1 && rdlen == 4 {
			ips = append(ips, net.IPv4(m[off], m[off+1], m[off+2], m[off+3]))
		}
		off += rdlen
	}
	return ips, nil
}

// ---------------- HTTP 探测 ----------------

func netErrText(err error) string {
	if err == nil {
		return ""
	}
	var dnsErr *net.DNSError
	var certErr *tls.CertificateVerificationError
	var uaErr x509.UnknownAuthorityError
	var hostErr x509.HostnameError
	s := err.Error()
	switch {
	case errors.As(err, &dnsErr):
		return "域名解析失败"
	case errors.As(err, &certErr), errors.As(err, &uaErr), errors.As(err, &hostErr), strings.Contains(s, "x509:"):
		return "证书不对（可能被中间人劫持 / 系统时间不对）"
	case strings.Contains(s, "proxyconnect"):
		return "代理连不上"
	case strings.Contains(s, "actively refused") || strings.Contains(s, "connection refused"):
		return "连接被拒绝"
	case strings.Contains(s, "forcibly closed") || strings.Contains(s, "connection reset"):
		return "连接被重置（可能被拦截）"
	case strings.Contains(s, "access permissions") || strings.Contains(s, "forbidden by its access"):
		return "被系统 / 防火墙禁止访问"
	case strings.Contains(s, "timeout") || strings.Contains(s, "deadline exceeded") || strings.Contains(s, "did not properly respond"):
		return "超时"
	case strings.Contains(s, "network is unreachable") || strings.Contains(s, "unreachable network"):
		return "网络不可达"
	}
	return truncate(s, 120)
}

type probeResult struct {
	OK     bool
	Status int
	Ms     int64
	Remote string
	Err    error
	Body   string
	Issuer string
	Date   time.Time
}

func newClient(proxy func(*http.Request) (*url.URL, error), dial func(ctx context.Context, network, addr string) (net.Conn, error), remote *string) *http.Client {
	d := &net.Dialer{Timeout: 7 * time.Second}
	if dial == nil {
		dial = d.DialContext
	}
	tr := &http.Transport{
		Proxy: proxy,
		DialContext: func(ctx context.Context, network, addr string) (net.Conn, error) {
			c, err := dial(ctx, network, addr)
			if err == nil && remote != nil {
				*remote = c.RemoteAddr().String()
			}
			return c, err
		},
		TLSHandshakeTimeout:   8 * time.Second,
		ResponseHeaderTimeout: 10 * time.Second,
		DisableKeepAlives:     true,
	}
	return &http.Client{Transport: tr, Timeout: 15 * time.Second,
		CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }}
}

func probe(target string, proxy func(*http.Request) (*url.URL, error)) probeResult {
	var res probeResult
	start := time.Now()
	resp, err := newClient(proxy, nil, &res.Remote).Get(target)
	res.Ms = time.Since(start).Milliseconds()
	if err != nil {
		res.Err = err
		return res
	}
	defer resp.Body.Close()
	b, _ := io.ReadAll(io.LimitReader(resp.Body, 4096))
	res.OK = true
	res.Status = resp.StatusCode
	res.Body = string(b)
	if d, err := http.ParseTime(resp.Header.Get("Date")); err == nil {
		res.Date = d
	}
	if resp.TLS != nil && len(resp.TLS.PeerCertificates) > 0 {
		c := resp.TLS.PeerCertificates[0]
		res.Issuer = c.Issuer.CommonName
		if len(c.Issuer.Organization) > 0 {
			res.Issuer += " / " + c.Issuer.Organization[0]
		}
	}
	return res
}

func fetchDirect(target string, limit int64, timeout time.Duration) (string, error) {
	c := newClient(nil, nil, nil)
	c.Timeout = timeout
	resp, err := c.Get(target)
	if err != nil {
		return "", err
	}
	defer resp.Body.Close()
	if resp.StatusCode >= 400 {
		return "", fmt.Errorf("HTTP %d", resp.StatusCode)
	}
	b, err := io.ReadAll(io.LimitReader(resp.Body, limit))
	return string(b), err
}

type target struct {
	Name, URL, Expect string
}

var directTargets = []target{
	{"金凤凰接口 api", "https://api.jinfenghuang.vip/actuator/health", ""},
	{"金凤凰实时连接 ws", "https://ws.jinfenghuang.vip/ws", ""},
	{"金凤凰下载 dl", "https://dl.jinfenghuang.vip/updatesoft/yqlversion.json", ""},
	{"百度", "https://www.baidu.com/", ""},
	{"微软联网检测", "http://www.msftconnecttest.com/connecttest.txt", "Microsoft Connect Test"},
}

func checkConnectivity(r *Report, st *State) {
	r.Section("连通性测试（直连 = 不走代理；走代理 = 和其它软件一样走系统代理）")
	direct := make([]probeResult, len(directTargets))
	var wg sync.WaitGroup
	for i, t := range directTargets {
		wg.Add(1)
		go func(i int, t target) { defer wg.Done(); direct[i] = probe(t.URL, nil) }(i, t)
	}
	var viaProxy []probeResult
	var proxyFn func(*http.Request) (*url.URL, error)
	if st.ProxyServer != "" {
		if u := proxyURLFor(st.ProxyServer); u != nil {
			proxyFn = http.ProxyURL(u)
			viaProxy = make([]probeResult, 2)
			for i, t := range directTargets[:1] {
				wg.Add(1)
				go func(i int, t target) { defer wg.Done(); viaProxy[i] = probe(t.URL, proxyFn) }(i, t)
			}
			wg.Add(1)
			go func() { defer wg.Done(); viaProxy[1] = probe(directTargets[3].URL, proxyFn) }()
		}
	}
	wg.Wait()

	okCount := 0
	for i, t := range directTargets {
		p := direct[i]
		if p.OK && (t.Expect == "" || strings.Contains(p.Body, t.Expect)) {
			okCount++
			extra := ""
			if p.Issuer != "" {
				extra = "  证书签发：" + p.Issuer
			}
			r.Linef("  直连 %-12s 成功 HTTP %d  %dms  %s%s", t.Name, p.Status, p.Ms, p.Remote, extra)
		} else if p.OK {
			r.Linef("  直连 %-12s 内容不对（HTTP %d，%s）", t.Name, p.Status, truncate(strings.TrimSpace(p.Body), 60))
		} else {
			r.Linef("  直连 %-12s 失败：%s  （%v）", t.Name, netErrText(p.Err), p.Err)
		}
	}
	apiOK, baiduOK := direct[0].OK, direct[3].OK
	st.DirectOK = apiOK
	switch {
	case okCount == 0:
		r.Bad("", "直连全部失败：电脑本身连不上网，或者被防火墙 / Winsock / 虚拟网卡整体拦截")
	case !apiOK && baiduOK:
		r.Bad("", "能上百度但连不上金凤凰服务器（%s）：可能是针对我们的拦截（hosts / 防火墙规则 / DNS）", netErrText(direct[0].Err))
	case apiOK && !baiduOK:
		r.Note("", "金凤凰服务器能连上，百度连不上（%s）", netErrText(direct[3].Err))
	}
	for _, p := range direct {
		if p.Err != nil && strings.Contains(netErrText(p.Err), "证书") {
			r.Bad("", "HTTPS 证书校验失败：可能有软件在做中间人劫持（装了自己的根证书），或系统时间不对")
			break
		}
	}
	if !direct[4].OK && baiduOK {
		r.Note("", "微软联网检测地址打不开（%s）：Windows 可能误判为没网，部分软件跟着提示无网", netErrText(direct[4].Err))
	}

	if viaProxy != nil {
		names := []string{"金凤凰接口 api", "百度"}
		failed := 0
		for i, p := range viaProxy {
			if p.OK {
				r.Linef("  走系统代理 %-10s 成功 HTTP %d  %dms", names[i], p.Status, p.Ms)
			} else {
				failed++
				r.Linef("  走系统代理 %-10s 失败：%s  （%v）", names[i], netErrText(p.Err), p.Err)
			}
		}
		if failed == len(viaProxy) && okCount > 0 {
			st.ProxyBroken = true
			r.Bad("proxy", "走系统代理全部失败、直连正常 → 就是系统代理把网搞断的，关掉系统代理即可恢复")
		}
	}

	for _, p := range []probeResult{direct[0], direct[3]} {
		if !p.Date.IsZero() {
			off := time.Since(p.Date)
			r.Linef("  系统时间：本机 %s，服务器 %s", time.Now().Format("2006-01-02 15:04:05"), p.Date.Local().Format("2006-01-02 15:04:05"))
			if off > 5*time.Minute || off < -5*time.Minute {
				st.TimeOffset = off
				r.Bad("time", "系统时间差了 %s：HTTPS 证书会校验失败，很多软件都连不上", off.Round(time.Second))
			}
			break
		}
	}
}

func proxyURLFor(server string) *url.URL {
	eps := parseProxyServer(server)
	var pick *proxyEP
	for i := range eps {
		if eps[i].Scheme == "https" {
			pick = &eps[i]
		}
	}
	if pick == nil {
		for i := range eps {
			if eps[i].Scheme == "http" {
				pick = &eps[i]
			}
		}
	}
	if pick == nil && len(eps) > 0 {
		pick = &eps[0]
	}
	if pick == nil {
		return nil
	}
	scheme := "http"
	if pick.Scheme == "socks" {
		scheme = "socks5"
	}
	return &url.URL{Scheme: scheme, Host: pick.Addr()}
}

// ---------------- 上传报告 ----------------

// robustDial：系统 DNS 不行就用公共 DNS 解析，再直连（不走任何代理）
func robustDial(ctx context.Context, network, addr string) (net.Conn, error) {
	d := &net.Dialer{Timeout: 8 * time.Second}
	c, err := d.DialContext(ctx, network, addr)
	if err == nil {
		return c, nil
	}
	host, port, splitErr := net.SplitHostPort(addr)
	if splitErr != nil {
		return nil, err
	}
	ips, perr := lookupPublic(host)
	if perr != nil {
		return nil, err
	}
	for _, ip := range ips {
		if badAnswer(ip) != "" {
			continue
		}
		if c2, err2 := d.DialContext(ctx, network, net.JoinHostPort(ip.String(), port)); err2 == nil {
			return c2, nil
		}
	}
	return nil, err
}

func uploadReport(r *Report, account, pcName, prefix string) error {
	body, _ := json.Marshal(map[string]string{
		"account":     account,
		"pcName":      pcName,
		"summary":     r.Summary(prefix),
		"toolVersion": toolVersion,
		"content":     r.Text(),
	})
	c := newClient(nil, robustDial, nil)
	c.Timeout = 30 * time.Second
	var lastErr error
	for attempt := 0; attempt < 2; attempt++ {
		resp, err := c.Post(uploadURL, "application/json; charset=utf-8", bytes.NewReader(body))
		if err != nil {
			lastErr = errors.New(netErrText(err))
			time.Sleep(time.Second)
			continue
		}
		b, _ := io.ReadAll(io.LimitReader(resp.Body, 4096))
		resp.Body.Close()
		if resp.StatusCode == 200 {
			return nil
		}
		var e struct{ Error string }
		_ = json.Unmarshal(b, &e)
		if e.Error != "" {
			return errors.New(e.Error)
		}
		return fmt.Errorf("HTTP %d", resp.StatusCode)
	}
	return lastErr
}
