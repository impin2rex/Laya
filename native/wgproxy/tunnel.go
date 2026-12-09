// Package wgproxy is an in-app WireGuard client for iOS, where a sideloaded app has no Network Extension.
// It runs wireguard-go on a userspace network stack and exposes it as an HTTP proxy on 127.0.0.1, so only the
// app's own traffic goes through the tunnel. Bound for Swift with gomobile (scripts/build-wgproxy.sh).
package wgproxy

import (
	"errors"
	"fmt"
	"net"
	"net/netip"
	"sync"

	"golang.zx2c4.com/wireguard/conn"
	"golang.zx2c4.com/wireguard/device"
	"golang.zx2c4.com/wireguard/tun/netstack"
)

var (
	mu       sync.Mutex
	dev      *device.Device
	listener net.Listener
)

// Start brings the tunnel up from a wg-quick .conf and serves an HTTP proxy for it on 127.0.0.1:port.
// Starting again replaces the running tunnel.
func Start(conf string, port int) error {
	mu.Lock()
	defer mu.Unlock()
	stopLocked()

	c, err := parseConf(conf)
	if err != nil {
		return err
	}
	uapi, err := c.uapi()
	if err != nil {
		return err
	}
	dns := c.dns
	if len(dns) == 0 {
		dns = []netip.Addr{netip.MustParseAddr("1.1.1.1")}
	}
	tdev, tnet, err := netstack.CreateNetTUN(c.addresses, dns, c.mtu)
	if err != nil {
		return fmt.Errorf("netstack: %w", err)
	}
	d := device.NewDevice(tdev, conn.NewDefaultBind(), device.NewLogger(device.LogLevelError, "laya-wg "))
	if err := d.IpcSet(uapi); err != nil {
		d.Close()
		return fmt.Errorf("configure: %w", err)
	}
	if err := d.Up(); err != nil {
		d.Close()
		return fmt.Errorf("up: %w", err)
	}
	l, err := net.Listen("tcp", fmt.Sprintf("127.0.0.1:%d", port))
	if err != nil {
		d.Close()
		return fmt.Errorf("listen: %w", err)
	}
	dev, listener = d, l
	go serveProxy(l, tnet.DialContext)
	return nil
}

// Stop tears the tunnel and its proxy down.
func Stop() {
	mu.Lock()
	defer mu.Unlock()
	stopLocked()
}

func stopLocked() {
	if listener != nil {
		listener.Close()
		listener = nil
	}
	if dev != nil {
		dev.Close()
		dev = nil
	}
}

var _ = errors.New
