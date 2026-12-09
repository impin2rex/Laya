package wgproxy

import (
	"context"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"net/netip"
	"net/url"
	"strings"
	"testing"
)

const (
	k1 = "yAnz5TF+lXXJte14tji3zlMNq+hd2rYUIgJBgB3fBmk="
	k2 = "xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg="
)

const sample = `# provider
[Interface]
PrivateKey = ` + k1 + `
Address = 10.2.0.2/32, fd00::2/128
DNS = 10.2.0.1, example.lan
MTU = 1380

[Peer]
PublicKey = ` + k2 + ` # server
AllowedIPs = 0.0.0.0/0
AllowedIPs = ::/0
Endpoint = vpn.example.net:51820
PersistentKeepalive = 25
`

func TestParseConf(t *testing.T) {
	c, err := parseConf(sample)
	if err != nil {
		t.Fatal(err)
	}
	if len(c.addresses) != 2 || c.addresses[0] != netip.MustParseAddr("10.2.0.2") || c.mtu != 1380 {
		t.Fatalf("interface: %+v", c)
	}
	if len(c.dns) != 1 { // the search domain is dropped
		t.Fatalf("dns: %v", c.dns)
	}
	p := c.peers[0]
	if len(p.allowedIPs) != 2 || p.keepalive != 25 || p.endpoint != "vpn.example.net:51820" {
		t.Fatalf("peer: %+v", p)
	}
}

func TestParseConfRejects(t *testing.T) {
	for _, bad := range []string{"", "[Interface]\nPrivateKey = x\n", "nonsense", strings.Replace(sample, "[Peer]", "[Bogus]", 1)} {
		if _, err := parseConf(bad); err == nil {
			t.Errorf("accepted %q", bad)
		}
	}
}

func TestUapiResolvesHostnameAndHexesKeys(t *testing.T) {
	old := resolver
	defer func() { resolver = old }()
	resolver = func(ctx context.Context, host string) ([]netip.Addr, error) {
		return []netip.Addr{netip.MustParseAddr("2001:db8::9"), netip.MustParseAddr("203.0.113.9")}, nil
	}
	c, _ := parseConf(sample)
	u, err := c.uapi()
	if err != nil {
		t.Fatal(err)
	}
	for _, want := range []string{"endpoint=203.0.113.9:51820\n", "persistent_keepalive_interval=25\n", "allowed_ip=0.0.0.0/0\n", "allowed_ip=::/0\n"} {
		if !strings.Contains(u, want) {
			t.Errorf("missing %q in\n%s", want, u)
		}
	}
	if strings.Contains(u, k1) || !strings.HasPrefix(u, "private_key=c80") { // 0xc8 = 'y'(0x32)>>... base64 'yA' -> 0xc8 0x..
		t.Errorf("private key not hex-encoded:\n%s", u)
	}
}

func TestProxyConnectAndForward(t *testing.T) {
	origin := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { io.WriteString(w, "hello "+r.URL.Path) }))
	defer origin.Close()
	l, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer l.Close()
	var dialed []string
	dial := func(ctx context.Context, network, addr string) (net.Conn, error) {
		dialed = append(dialed, addr)
		return (&net.Dialer{}).DialContext(ctx, network, addr)
	}
	go serveProxy(l, dial)

	pu, _ := url.Parse("http://" + l.Addr().String())
	client := &http.Client{Transport: &http.Transport{Proxy: http.ProxyURL(pu)}}
	// Plain http: absolute-URI forwarding.
	resp, err := client.Get(origin.URL + "/a")
	if err != nil {
		t.Fatal(err)
	}
	b, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if string(b) != "hello /a" {
		t.Fatalf("forward got %q", b)
	}
	// CONNECT: a TLS origin exercises the tunnelled path.
	tlsOrigin := httptest.NewTLSServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { io.WriteString(w, "secure") }))
	defer tlsOrigin.Close()
	tc := tlsOrigin.Client()
	tc.Transport.(*http.Transport).Proxy = http.ProxyURL(pu)
	resp, err = tc.Get(tlsOrigin.URL)
	if err != nil {
		t.Fatal(err)
	}
	b, _ = io.ReadAll(resp.Body)
	resp.Body.Close()
	if string(b) != "secure" {
		t.Fatalf("connect got %q", b)
	}
	if len(dialed) < 2 {
		t.Fatalf("expected both requests to dial through the tunnel, got %v", dialed)
	}
}
