// Laya starts one userspace WireGuard tunnel per profile. The process inherits
// no credentials via arguments. The pipe carrying the profile is also its lease.
package main

import (
	"context"
	"encoding/binary"
	"errors"
	"fmt"
	"io"
	"log"
	"net"
	"os"
	"time"

	"golang.zx2c4.com/wireguard/conn"
	"golang.zx2c4.com/wireguard/device"
	"golang.zx2c4.com/wireguard/tun/netstack"
)

const (
	maxProfileBytes = 65536
	startupTimeout  = 15 * time.Second
	probeAddress    = "music.youtube.com:443"
	invalidProfile  = "ERROR PROFILE"
	unavailable     = "ERROR CONNECT"
)

type tunnel struct {
	dial  dialContext
	close func()
}

func main() {
	log.SetOutput(io.Discard)
	if len(os.Args) != 1 {
		fmt.Fprintln(os.Stdout, invalidProfile)
		return
	}
	run(os.Stdin, os.Stdout, startTunnel)
}

func readProfile(r io.Reader) ([]byte, error) {
	var size uint32
	if binary.Read(r, binary.BigEndian, &size) != nil || size == 0 || size > maxProfileBytes {
		return nil, errProfile
	}
	raw := make([]byte, size)
	if _, err := io.ReadFull(r, raw); err != nil {
		clear(raw)
		return nil, errProfile
	}
	return raw, nil
}

func run(in io.Reader, out io.Writer, start func(context.Context, []byte) (*tunnel, error)) {
	raw, err := readProfile(in)
	if err != nil {
		fmt.Fprintln(out, invalidProfile)
		return
	}

	lease, release := context.WithCancel(context.Background())
	defer release()
	go func() {
		_, _ = io.Copy(io.Discard, in)
		release()
	}()

	// Even a platform DNS call which has not yet observed cancellation must
	// not keep this helper alive after the application closes its pipe.
	startup, cancel := context.WithTimeout(lease, startupTimeout)
	defer cancel()
	type result struct {
		link *tunnel
		err  error
	}
	ready := make(chan result)
	go func() {
		link, err := start(startup, raw)
		clear(raw)
		if err == nil {
			var probe net.Conn
			probe, err = link.dial(startup, "tcp", probeAddress)
			if err == nil {
				probe.Close()
			}
		}
		select {
		case ready <- result{link, err}:
		case <-startup.Done():
			if link != nil {
				link.close()
			}
		}
	}()
	select {
	case <-startup.Done():
		fmt.Fprintln(out, unavailable)
	case answer := <-ready:
		cancel()
		if answer.link != nil {
			defer answer.link.close()
		}
		if errors.Is(answer.err, errProfile) {
			fmt.Fprintln(out, invalidProfile)
			return
		}
		if answer.err != nil || lease.Err() != nil {
			fmt.Fprintln(out, unavailable)
			return
		}
		listener, err := net.Listen("tcp4", "127.0.0.1:0")
		if err != nil {
			fmt.Fprintln(out, unavailable)
			return
		}
		defer listener.Close()
		if _, err := fmt.Fprintf(out, "READY %d\n", listener.Addr().(*net.TCPAddr).Port); err != nil {
			return
		}
		serve(lease, listener, answer.link.dial)
	}
}

func startTunnel(ctx context.Context, raw []byte) (*tunnel, error) {
	config, err := parseProfile(ctx, raw)
	if err != nil {
		return nil, err
	}
	dev, network, err := openTunnel(config, conn.NewDefaultBind())
	if err != nil {
		return nil, err
	}
	// Both the readiness check and every CONNECT go through netstack's DNS
	// resolver and TCP stack. There is deliberately no host dialer here.
	return &tunnel{dial: network.DialContext, close: dev.Close}, nil
}

func openTunnel(config *profile, bind conn.Bind) (*device.Device, *netstack.Net, error) {
	tun, network, err := netstack.CreateNetTUN(config.Addresses, config.DNS, config.MTU)
	if err != nil {
		return nil, nil, errProfile
	}
	dev := device.NewDevice(tun, bind, device.NewLogger(device.LogLevelSilent, ""))
	if err := dev.IpcSet(config.IPC); err != nil {
		dev.Close()
		return nil, nil, errProfile
	}
	if err := dev.Up(); err != nil {
		dev.Close()
		return nil, nil, err
	}
	return dev, network, nil
}
