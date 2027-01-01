package main

import (
	"bytes"
	"context"
	"encoding/base64"
	"errors"
	"net/netip"
	"slices"
	"strings"
	"testing"
	"time"
)

func syntheticProfileKey(value byte) string {
	return base64.StdEncoding.EncodeToString(bytes.Repeat([]byte{value}, 32))
}

func sampleProfile() string {
	return "[Interface]\nPrivateKey = " + syntheticProfileKey(1) +
		"\nAddress = 10.0.0.42/24\nDNS = 10.0.0.1\n" +
		"[Peer]\nPublicKey = " + syntheticProfileKey(2) +
		"\nAllowedIPs = 0.0.0.0/0\nEndpoint = 192.0.2.1:51820\n"
}

func TestProfileNumericEndpoint(t *testing.T) {
	p, err := parseProfile(context.Background(), []byte(sampleProfile()))
	if err != nil {
		t.Fatal("rejected a minimal profile")
	}
	if p.MTU != 1420 || len(p.Addresses) != 1 || p.Addresses[0].String() != "10.0.0.42" ||
		len(p.DNS) != 1 || p.DNS[0].String() != "10.0.0.1" {
		t.Error("incorrect netstack configuration")
	}
	want := "private_key=" + strings.Repeat("01", 32) + "\nlisten_port=0\nreplace_peers=true\n" +
		"public_key=" + strings.Repeat("02", 32) + "\nendpoint=192.0.2.1:51820\n" +
		"persistent_keepalive_interval=0\nallowed_ip=0.0.0.0/0\n"
	if p.IPC != want {
		t.Error("unexpected device configuration")
	}
}

func TestProfileDualStack(t *testing.T) {
	raw := strings.Replace(sampleProfile(), "[Peer]", "Address=fd00::1/64, 10.0.0.42\n"+
		"DNS=fd00::2, 10.0.0.2\nListenPort=12345\nMTU=1330 # comment\n[peer]", 1)
	raw += "AllowedIPs = ::/0, 10.0.1.14/24\nPersistentKeepalive = 25\nPresharedKey = " + syntheticProfileKey(3) + "\n"
	raw = strings.Replace(raw, "192.0.2.1", "[2001:db8::1]", 1)
	p, err := parseProfile(context.Background(), []byte("\ufeff"+strings.ReplaceAll(raw, "\n", "\r\n")))
	if err != nil {
		t.Fatal("rejected a dual-stack profile")
	}
	if p.MTU != 1330 || !slices.Equal(p.Addresses, []netip.Addr{netip.MustParseAddr("10.0.0.42"), netip.MustParseAddr("fd00::1")}) ||
		len(p.DNS) != 3 || p.DNS[1].String() != "fd00::2" {
		t.Error("lost address, DNS, or MTU settings")
	}
	for _, field := range []string{"listen_port=12345", "endpoint=[2001:db8::1]:51820", "persistent_keepalive_interval=25",
		"preshared_key=" + strings.Repeat("03", 32), "allowed_ip=::/0", "allowed_ip=10.0.1.0/24"} {
		if !strings.Contains(p.IPC, field+"\n") {
			t.Error("missing UAPI setting")
		}
	}
}

func TestProfileIgnoresWhatOnlyTheHostWouldUse(t *testing.T) {
	raw := strings.Replace(sampleProfile(), "DNS = 10.0.0.1", "DNS = 10.0.0.1, corp.local\nSaveConfig = true", 1)
	p, err := parseProfile(context.Background(), []byte(raw))
	if err != nil {
		t.Fatal("rejected a profile wg-quick accepts")
	}
	if len(p.DNS) != 1 || p.DNS[0].String() != "10.0.0.1" || strings.Contains(p.IPC, "corp") {
		t.Error("did not keep just the DNS server")
	}
}

func TestProfileBootstrapIsBoundedAndCachedAcrossPeers(t *testing.T) {
	raw := strings.Replace(sampleProfile(), "192.0.2.1", "vpn.example", 1) +
		"[Peer]\nEndpoint=VPN.example:9000\nAllowedIPs=10.0.0.5\nPersistentKeepalive=off\nPublicKey=" + syntheticProfileKey(4)
	calls := 0
	lookup := func(ctx context.Context, network, host string) ([]netip.Addr, error) {
		calls++
		deadline, bounded := ctx.Deadline()
		if !bounded || time.Until(deadline) > 5*time.Second || host != "vpn.example" || network != "ip" {
			t.Error("unexpected bootstrap query or timeout")
		}
		return []netip.Addr{netip.MustParseAddr("2001:db8::1")}, nil
	}
	p, err := parseProfileWithLookup(context.Background(), []byte(raw), lookup)
	if err != nil || calls != 1 {
		t.Fatal("expected one successful endpoint lookup")
	}
	if strings.Contains(p.IPC, "example") || !strings.Contains(p.IPC, "endpoint=[2001:db8::1]:51820\n") ||
		!strings.Contains(p.IPC, "endpoint=[2001:db8::1]:9000\n") || !strings.Contains(p.IPC, "allowed_ip=10.0.0.5/32\n") {
		t.Error("did not configure both peers with numeric endpoints")
	}
}

func TestProfileRejectsInvalidInputBeforeLookup(t *testing.T) {
	raw := strings.Replace(sampleProfile(), "192.0.2.1", "vpn.example", 1)
	replace := func(old, value string) string { return strings.Replace(raw, old, value, 1) }
	for name, input := range map[string]string{
		"empty":              "",
		"oversize":           raw + "#" + strings.Repeat("x", maxProfileBytes),
		"invalid section":    raw + "[Interface]",
		"script":             replace("[Peer]", "PostUp = echo example\n[Peer]"),
		"unsupported":        replace("[Peer]", "Table = auto\n[Peer]"),
		"duplicate":          raw + "PublicKey = " + syntheticProfileKey(4),
		"private":            replace(syntheticProfileKey(1), "invalid"),
		"zero public":        replace(syntheticProfileKey(2), syntheticProfileKey(0)),
		"preshared":          raw + "PresharedKey = invalid",
		"missing DNS":        replace("DNS = 10.0.0.1", ""),
		"hostname DNS":       replace("10.0.0.1", "dns.example"),
		"DNS outside routes": replace("0.0.0.0/0", "192.0.2.0/24"),
		"DNS wrong family":   replace("10.0.0.42/24", "fd00::4"),
		"address":            replace("10.0.0.42/24", "10.0.0.42/36"),
		"MTU":                replace("[Peer]", "MTU=100\n[Peer]"),
		"port":               replace("51820", "65536"),
		"hostname":           replace("vpn.example", "vpn..example"),
		"endpoint":           replace("vpn.example:51820", "vpn.example"),
		"route":              replace("0.0.0.0/0", "unknown"),
		"keepalive":          raw + "PersistentKeepalive=-1",
		"duplicate peer":     raw + "[Peer]\nPublicKey=" + syntheticProfileKey(2) + "\nEndpoint=192.0.2.2:1001\nAllowedIPs=10.0.0.1/32",
		"unknown UAPI":       raw + "remove=true",
		"embedded control":   replace("vpn.example", "vpn\x00example"),
	} {
		t.Run(name, func(t *testing.T) {
			p, err := parseProfileWithLookup(context.Background(), []byte(input), func(context.Context, string, string) ([]netip.Addr, error) {
				t.Fatal("lookup before validation completed")
				return nil, nil
			})
			if p != nil || err != errProfile {
				t.Error("expected an opaque validation failure")
			}
		})
	}
}

func TestProfileRedactsLookupErrorsAndHonorsCancellation(t *testing.T) {
	raw := []byte(strings.Replace(sampleProfile(), "192.0.2.1", "vpn.example", 1))
	lookup := func(context.Context, string, string) ([]netip.Addr, error) {
		return nil, errors.New("resolver detail that must stay private")
	}
	if p, err := parseProfileWithLookup(context.Background(), raw, lookup); p != nil || err != errEndpoint {
		t.Error("expected a redacted endpoint error")
	}
	ctx, cancel := context.WithCancel(context.Background())
	cancel()
	if p, err := parseProfileWithLookup(ctx, raw, nil); p != nil || err != errEndpoint {
		t.Error("ignored cancellation")
	}
}
