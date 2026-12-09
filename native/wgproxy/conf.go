package wgproxy

import (
	"context"
	"encoding/base64"
	"encoding/hex"
	"errors"
	"fmt"
	"net"
	"net/netip"
	"strconv"
	"strings"
	"time"
)

// peerConf and tunnelConf are a wg-quick .conf reduced to what a userspace tunnel needs. The Kotlin side
// (shared/.../data/net/WireGuardConfig.kt) has already validated the file; this parse is the one the tunnel trusts.
type peerConf struct {
	publicKey, presharedKey string
	allowedIPs              []netip.Prefix
	endpoint                string // host:port as written
	keepalive               int
}

type tunnelConf struct {
	privateKey string
	addresses  []netip.Addr
	dns        []netip.Addr
	mtu        int
	peers      []peerConf
}

func parseConf(text string) (*tunnelConf, error) {
	c := &tunnelConf{mtu: 1280}
	var section string
	var peer *peerConf
	flush := func() {
		if peer != nil {
			c.peers = append(c.peers, *peer)
			peer = nil
		}
	}
	for n, raw := range strings.Split(strings.TrimPrefix(text, "\xef\xbb\xbf"), "\n") {
		line := strings.TrimSpace(strings.SplitN(raw, "#", 2)[0])
		if line == "" {
			continue
		}
		if strings.HasPrefix(line, "[") {
			flush()
			section = strings.ToLower(strings.Trim(line, "[] \t"))
			if section == "peer" {
				peer = &peerConf{}
			} else if section != "interface" {
				return nil, fmt.Errorf("line %d: unknown section %q", n+1, section)
			}
			continue
		}
		k, v, ok := strings.Cut(line, "=")
		if !ok {
			return nil, fmt.Errorf("line %d: expected key = value", n+1)
		}
		k, v = strings.ToLower(strings.TrimSpace(k)), strings.TrimSpace(v)
		var err error
		switch {
		case section == "interface" && k == "privatekey":
			c.privateKey = v
		case section == "interface" && k == "address":
			for _, p := range splitList(v) {
				a, e := parseAddr(p)
				if e != nil {
					err = e
					break
				}
				c.addresses = append(c.addresses, a)
			}
		case section == "interface" && k == "dns":
			for _, p := range splitList(v) {
				// DNS may also list search domains; only addresses are useful here.
				if a, e := netip.ParseAddr(p); e == nil {
					c.dns = append(c.dns, a)
				}
			}
		case section == "interface" && k == "mtu":
			c.mtu, err = strconv.Atoi(v)
		case section == "peer" && k == "publickey":
			peer.publicKey = v
		case section == "peer" && k == "presharedkey":
			peer.presharedKey = v
		case section == "peer" && k == "endpoint":
			peer.endpoint = v
		case section == "peer" && k == "persistentkeepalive":
			if v != "off" {
				peer.keepalive, err = strconv.Atoi(v)
			}
		case section == "peer" && k == "allowedips":
			for _, p := range splitList(v) {
				pre, e := netip.ParsePrefix(p)
				if e != nil {
					if a, e2 := netip.ParseAddr(p); e2 == nil {
						pre, e = netip.PrefixFrom(a, a.BitLen()), nil
					}
				}
				if e != nil {
					err = e
					break
				}
				peer.allowedIPs = append(peer.allowedIPs, pre)
			}
		}
		if err != nil {
			return nil, fmt.Errorf("line %d: %v", n+1, err)
		}
	}
	flush()
	if c.privateKey == "" || len(c.addresses) == 0 || len(c.peers) == 0 {
		return nil, errors.New("profile needs a PrivateKey, an Address and a Peer")
	}
	return c, nil
}

func splitList(v string) []string {
	var out []string
	for _, p := range strings.Split(v, ",") {
		if p = strings.TrimSpace(p); p != "" {
			out = append(out, p)
		}
	}
	return out
}

// parseAddr takes `10.2.0.2/32` or a bare address; the prefix length is the tunnel's business, not the stack's.
func parseAddr(s string) (netip.Addr, error) {
	if p, err := netip.ParsePrefix(s); err == nil {
		return p.Addr(), nil
	}
	return netip.ParseAddr(s)
}

func keyHex(b64 string) (string, error) {
	raw, err := base64.StdEncoding.DecodeString(b64)
	if err != nil || len(raw) != 32 {
		return "", errors.New("not a 32-byte WireGuard key")
	}
	return hex.EncodeToString(raw), nil
}

// resolver turns a peer's hostname into an address; wireguard-go's UAPI wants a literal. Overridable for tests.
var resolver = func(ctx context.Context, host string) ([]netip.Addr, error) {
	return net.DefaultResolver.LookupNetIP(ctx, "ip", host)
}

// resolveEndpoint returns ip:port for `host:port`, preferring IPv4 (many networks have no working IPv6).
func resolveEndpoint(ep string) (string, error) {
	host, port, err := net.SplitHostPort(ep)
	if err != nil {
		return "", err
	}
	if a, err := netip.ParseAddr(host); err == nil {
		return netip.AddrPortFrom(a, mustPort(port)).String(), nil
	}
	ctx, cancel := context.WithTimeout(context.Background(), 4*time.Second)
	defer cancel()
	addrs, err := resolver(ctx, host)
	if err != nil || len(addrs) == 0 {
		return "", fmt.Errorf("could not resolve %s", host)
	}
	pick := addrs[0]
	for _, a := range addrs {
		if a.Is4() {
			pick = a
			break
		}
	}
	return netip.AddrPortFrom(pick, mustPort(port)).String(), nil
}

func mustPort(p string) uint16 {
	n, _ := strconv.Atoi(p)
	return uint16(n)
}

// uapi is the configuration in wireguard-go's IpcSet text form.
func (c *tunnelConf) uapi() (string, error) {
	var b strings.Builder
	priv, err := keyHex(c.privateKey)
	if err != nil {
		return "", fmt.Errorf("PrivateKey: %w", err)
	}
	fmt.Fprintf(&b, "private_key=%s\n", priv)
	for _, p := range c.peers {
		pub, err := keyHex(p.publicKey)
		if err != nil {
			return "", fmt.Errorf("PublicKey: %w", err)
		}
		fmt.Fprintf(&b, "public_key=%s\n", pub)
		if p.presharedKey != "" {
			psk, err := keyHex(p.presharedKey)
			if err != nil {
				return "", fmt.Errorf("PresharedKey: %w", err)
			}
			fmt.Fprintf(&b, "preshared_key=%s\n", psk)
		}
		if p.endpoint != "" {
			ep, err := resolveEndpoint(p.endpoint)
			if err != nil {
				return "", err
			}
			fmt.Fprintf(&b, "endpoint=%s\n", ep)
		}
		if p.keepalive > 0 {
			fmt.Fprintf(&b, "persistent_keepalive_interval=%d\n", p.keepalive)
		}
		for _, ip := range p.allowedIPs {
			fmt.Fprintf(&b, "allowed_ip=%s\n", ip)
		}
	}
	return b.String(), nil
}
