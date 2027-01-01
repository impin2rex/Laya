package main

import (
	"bytes"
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

	"golang.zx2c4.com/wireguard/device"
)

// IPC includes keys. Keep the entire profile out of logs and diagnostics.
type profile struct {
	Addresses []netip.Addr
	DNS       []netip.Addr
	MTU       int
	IPC       string
}

var (
	errProfile  = errors.New("invalid WireGuard profile")
	errEndpoint = errors.New("WireGuard endpoint unavailable")
)

// Only the endpoint hostname needs bootstrap resolution. Application lookups
// use the literal DNS addresses passed to CreateNetTUN.
func parseProfile(ctx context.Context, config []byte) (*profile, error) {
	resolver := &net.Resolver{PreferGo: true}
	return parseProfileWithLookup(ctx, config, resolver.LookupNetIP)
}

type profileSection map[string][]string

// Read exactly one interface followed by one or more peers. Allow repeated
// list fields but reject duplicates of scalar fields and all host-side hooks.
func readSections(config []byte) ([]profileSection, error) {
	if len(config) == 0 || len(config) > maxProfileBytes || bytes.IndexByte(config, 0) >= 0 {
		return nil, errProfile
	}
	var sections []profileSection
	for _, line := range strings.Split(strings.TrimPrefix(string(config), "\ufeff"), "\n") {
		line, _, _ = strings.Cut(line, "#")
		line = strings.TrimSpace(line)
		if line == "" {
			continue
		}
		if (len(sections) == 0 && strings.EqualFold(line, "[Interface]")) ||
			(len(sections) > 0 && strings.EqualFold(line, "[Peer]")) {
			sections = append(sections, make(profileSection))
			continue
		}
		field, value, ok := strings.Cut(line, "=")
		field, value = strings.ToLower(strings.TrimSpace(field)), strings.TrimSpace(value)
		if !ok || len(sections) == 0 || value == "" || strings.ContainsRune(value, '\r') {
			return nil, errProfile
		}
		current := sections[len(sections)-1]
		if len(sections) == 1 {
			switch field {
			case "address", "dns", "privatekey", "listenport", "mtu":
			case "saveconfig":
				// Written by wg-quick for itself. This profile is only ever read.
				continue
			default:
				return nil, errProfile
			}
		} else {
			switch field {
			case "publickey", "presharedkey", "endpoint", "allowedips", "persistentkeepalive":
			default:
				return nil, errProfile
			}
		}
		switch field {
		case "address", "dns", "allowedips":
			for _, item := range strings.Split(value, ",") {
				current[field] = append(current[field], strings.TrimSpace(item))
			}
		default:
			if current[field] != nil {
				return nil, errProfile
			}
			current[field] = []string{value}
		}
	}
	if len(sections) < 2 {
		return nil, errProfile
	}
	return sections, nil
}

func (s profileSection) scalar(field string) string {
	if len(s[field]) == 0 {
		return ""
	}
	return s[field][0]
}

func profileKey(encoded string) (string, bool) {
	key, err := base64.StdEncoding.Strict().DecodeString(encoded)
	defer clear(key)
	if err != nil || len(key) != 32 || [32]byte(key) == [32]byte{} {
		return "", false
	}
	return hex.EncodeToString(key), true
}

func addressPrefix(value string) (netip.Prefix, bool) {
	if !strings.Contains(value, "/") {
		a, err := netip.ParseAddr(value)
		return netip.PrefixFrom(a, a.BitLen()), err == nil && a.Zone() == "" && !a.Is4In6()
	}
	p, err := netip.ParsePrefix(value)
	return p, err == nil && !p.Addr().Is4In6()
}

func (s profileSection) number(field string, fallback int) (int, bool) {
	value := s.scalar(field)
	if value == "" {
		return fallback, true
	}
	if field == "persistentkeepalive" && strings.EqualFold(value, "off") {
		return 0, true
	}
	n, err := strconv.ParseUint(value, 10, 16)
	return int(n), err == nil
}

type endpointLookup func(context.Context, string, string) ([]netip.Addr, error)

func parseProfileWithLookup(ctx context.Context, config []byte, lookup endpointLookup) (*profile, error) {
	sections, err := readSections(config)
	if err != nil {
		return nil, err
	}
	iface := sections[0]
	key, keyOK := profileKey(iface.scalar("privatekey"))
	port, portOK := iface.number("listenport", 0)
	mtu, mtuOK := iface.number("mtu", 1420)
	if !keyOK || !portOK || !mtuOK || mtu < 576 || mtu > device.MaxContentSize {
		return nil, errProfile
	}
	p := &profile{MTU: mtu}
	seen := make(map[netip.Addr]bool)
	for _, value := range iface["address"] {
		prefix, ok := addressPrefix(value)
		addr := prefix.Addr()
		if !ok || !addr.IsGlobalUnicast() || (addr.Is6() && mtu < 1280) {
			return nil, errProfile
		}
		if !seen[addr] {
			p.Addresses = append(p.Addresses, addr)
			seen[addr] = true
		}
	}
	for _, value := range iface["dns"] {
		ip, err := netip.ParseAddr(value)
		if err != nil && isHostname(value) {
			// As in wg-quick, a name among the servers is a search domain. Every host asked for here is complete.
			continue
		}
		if err != nil || !ip.IsGlobalUnicast() || ip.Is4In6() || ip.Zone() != "" {
			return nil, errProfile
		}
		p.DNS = append(p.DNS, ip)
	}
	if len(p.Addresses) == 0 || len(p.DNS) == 0 {
		return nil, errProfile
	}

	peers := make([]profilePeer, 0, len(sections)-1)
	keys := make(map[string]bool)
	routes := make(map[netip.Prefix]bool)
	for _, fields := range sections[1:] {
		peer, err := parsePeer(fields, routes)
		if err != nil || keys[peer.public] {
			return nil, errProfile
		}
		keys[peer.public] = true
		peers = append(peers, peer)
	}
	if !hasDNSRoute(p, routes) {
		return nil, errProfile
	}

	// Validate the entire input before doing any DNS work. One deadline
	// covers all peers, including those sharing a bootstrap hostname.
	ctx, cancel := context.WithTimeout(ctx, 5*time.Second)
	defer cancel()
	cache := make(map[string]netip.Addr)
	var ipc strings.Builder
	fmt.Fprintf(&ipc, "private_key=%s\nlisten_port=%d\nreplace_peers=true\n", key, port)
	for _, peer := range peers {
		if ctx.Err() != nil {
			return nil, errEndpoint
		}
		endpoint, err := peer.resolve(ctx, lookup, cache)
		if err != nil {
			return nil, err
		}
		fmt.Fprintf(&ipc, "public_key=%s\nendpoint=%s\npersistent_keepalive_interval=%d\n", peer.public, endpoint, peer.interval)
		if peer.psk != "" {
			fmt.Fprintf(&ipc, "preshared_key=%s\n", peer.psk)
		}
		for _, route := range peer.allowed {
			fmt.Fprintf(&ipc, "allowed_ip=%s\n", route)
		}
	}
	p.IPC = ipc.String()
	return p, nil
}

type profilePeer struct {
	public, psk, endpoint string
	interval              int
	allowed               []netip.Prefix
}

func parsePeer(fields profileSection, routes map[netip.Prefix]bool) (profilePeer, error) {
	var peer profilePeer
	public, ok := profileKey(fields.scalar("publickey"))
	interval, valid := fields.number("persistentkeepalive", 0)
	peer.endpoint = fields.scalar("endpoint")
	if !ok || !valid || len(fields["allowedips"]) == 0 || !validEndpoint(peer.endpoint) {
		return peer, errProfile
	}
	peer.public, peer.interval = public, interval
	if value := fields.scalar("presharedkey"); value != "" {
		peer.psk, ok = profileKey(value)
		if !ok {
			return peer, errProfile
		}
	}
	for _, value := range fields["allowedips"] {
		prefix, ok := addressPrefix(value)
		prefix = prefix.Masked()
		if !ok || routes[prefix] {
			return peer, errProfile
		}
		routes[prefix] = true
		peer.allowed = append(peer.allowed, prefix)
	}
	return peer, nil
}

func (peer profilePeer) resolve(ctx context.Context, lookup endpointLookup, cache map[string]netip.Addr) (string, error) {
	if endpoint, err := netip.ParseAddrPort(peer.endpoint); err == nil {
		return endpoint.String(), nil
	}
	host, service, _ := net.SplitHostPort(peer.endpoint)
	host = strings.ToLower(host)
	ip := cache[host]
	if !ip.IsValid() {
		ips, err := lookup(ctx, "ip", host)
		if err != nil || ctx.Err() != nil || len(ips) == 0 || !ips[0].IsGlobalUnicast() || ips[0].Zone() != "" {
			return "", errEndpoint
		}
		ip = ips[0].Unmap()
		cache[host] = ip
	}
	return net.JoinHostPort(ip.String(), service), nil
}

func hasDNSRoute(p *profile, routes map[netip.Prefix]bool) bool {
	families := make(map[int]bool)
	for _, addr := range p.Addresses {
		families[addr.BitLen()] = true
	}
	for _, dns := range p.DNS {
		if families[dns.BitLen()] {
			for route := range routes {
				if route.Contains(dns) {
					return true
				}
			}
		}
	}
	return false
}

func validEndpoint(value string) bool {
	if endpoint, err := netip.ParseAddrPort(value); err == nil {
		ip := endpoint.Addr()
		return endpoint.Port() != 0 && ip.Zone() == "" && !ip.Is4In6() && (ip.IsGlobalUnicast() || ip.IsLoopback())
	}
	host, service, err := net.SplitHostPort(value)
	port, portErr := strconv.ParseUint(service, 10, 16)
	return err == nil && portErr == nil && port != 0 && !strings.HasPrefix(value, "[") && isHostname(host)
}

func isHostname(host string) bool {
	host = strings.TrimSuffix(host, ".")
	if len(host) > 253 {
		return false
	}
	letter := false
	for _, label := range strings.Split(host, ".") {
		if len(label) == 0 || len(label) > 63 || label[0] == '-' || label[len(label)-1] == '-' {
			return false
		}
		for _, c := range label {
			if (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') {
				letter = true
			} else if (c < '0' || c > '9') && c != '-' {
				return false
			}
		}
	}
	return letter
}
