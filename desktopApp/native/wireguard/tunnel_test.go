package main

import (
	"bufio"
	"context"
	"crypto/ecdh"
	"crypto/rand"
	"encoding/base64"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/netip"
	"strconv"
	"strings"
	"testing"
	"time"

	"golang.org/x/net/dns/dnsmessage"
	"golang.zx2c4.com/wireguard/conn/bindtest"
)

// Both peers use netstack and exchange packets through in-memory channels.
// The only host socket touched by this test is the helper's loopback listener.
func TestWireGuardCarriesDNSAndConnect(t *testing.T) {
	binds := bindtest.NewChannelBinds()
	var keys [2]*ecdh.PrivateKey
	for i := range keys {
		key, err := ecdh.X25519().GenerateKey(rand.Reader)
		if err != nil {
			t.Fatal(err)
		}
		keys[i] = key
	}
	config := func(i int) []byte {
		return []byte(fmt.Sprintf("[Interface]\nPrivateKey = %s\nAddress = 10.71.0.%d/32\nDNS = 10.71.0.%d\n"+
			"[Peer]\nPublicKey = %s\nEndpoint = 127.0.0.1:%d\nAllowedIPs = 10.71.0.%d/32\n",
			base64.StdEncoding.EncodeToString(keys[i].Bytes()), i+1, 2-i,
			base64.StdEncoding.EncodeToString(keys[1-i].PublicKey().Bytes()), i+1, 2-i))
	}
	serverProfile, err := parseProfile(context.Background(), config(1))
	if err != nil {
		t.Fatal(err)
	}
	dev, network, err := openTunnel(serverProfile, binds[1])
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(dev.Close)
	dns, err := network.ListenUDPAddrPort(netip.MustParseAddrPort("10.71.0.2:53"))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { dns.Close() })
	server, err := network.ListenTCPAddrPort(netip.MustParseAddrPort("10.71.0.2:443"))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { server.Close() })

	dnsDone := make(chan error, 1)
	go func() { dnsDone <- answerDNS(dns) }()
	echoDone := make(chan error, 1)
	go func() {
		probe, err := server.Accept()
		if err != nil {
			echoDone <- err
			return
		}
		probe.Close()
		stream, err := server.Accept()
		if err != nil {
			echoDone <- err
			return
		}
		defer stream.Close()
		stream.SetDeadline(time.Now().Add(5 * time.Second))
		_, err = io.CopyN(stream, stream, 5)
		echoDone <- err
	}()

	_, lines := launch(t, config(0), func(ctx context.Context, raw []byte) (*tunnel, error) {
		p, err := parseProfile(ctx, raw)
		if err != nil {
			return nil, err
		}
		client, stack, err := openTunnel(p, binds[0])
		if err != nil {
			return nil, err
		}
		return &tunnel{dial: stack.DialContext, close: client.Close}, nil
	})
	status := nextStatus(t, lines)
	port, err := strconv.Atoi(strings.TrimSuffix(strings.TrimPrefix(status, "READY "), "\n"))
	if err != nil || port <= 0 || port > 65535 || status != fmt.Sprintf("READY %d\n", port) {
		t.Fatal("expected a loopback port after the tunnel probe")
	}
	socket, err := net.DialTimeout("tcp4", fmt.Sprintf("127.0.0.1:%d", port), time.Second)
	if err != nil {
		t.Fatal(err)
	}
	defer socket.Close()
	socket.SetDeadline(time.Now().Add(5 * time.Second))
	// Send data alongside the headers to exercise bytes buffered by net/http.
	_, err = io.WriteString(socket, "CONNECT i.ytimg.com:443 HTTP/1.1\r\nHost: i.ytimg.com:443\r\n\r\nhello")
	if err != nil {
		t.Fatal(err)
	}
	reader := bufio.NewReader(socket)
	response, err := http.ReadResponse(reader, &http.Request{Method: http.MethodConnect})
	if err != nil {
		t.Fatal(err)
	}
	if response.StatusCode != http.StatusOK {
		t.Fatalf("CONNECT status %d", response.StatusCode)
	}
	var echo [5]byte
	if _, err := io.ReadFull(reader, echo[:]); err != nil || string(echo[:]) != "hello" {
		t.Fatalf("relay did not deliver buffered data: %v", err)
	}
	if err := <-dnsDone; err != nil {
		t.Fatal(err)
	}
	if err := <-echoDone; err != nil {
		t.Fatal(err)
	}
}

func answerDNS(dns net.PacketConn) error {
	dns.SetDeadline(time.Now().Add(8 * time.Second))
	var buf [1500]byte
	for _, name := range []string{"music.youtube.com.", "i.ytimg.com."} {
		n, addr, err := dns.ReadFrom(buf[:])
		if err != nil {
			return err
		}
		var query dnsmessage.Message
		if err := query.Unpack(buf[:n]); err != nil {
			return err
		}
		if len(query.Questions) != 1 || query.Questions[0].Name.String() != name || query.Questions[0].Type != dnsmessage.TypeA {
			return fmt.Errorf("expected an A query for %s inside WireGuard", name)
		}
		query.Response = true
		query.RecursionAvailable = true
		query.Answers = []dnsmessage.Resource{{
			Header: dnsmessage.ResourceHeader{Name: query.Questions[0].Name, Class: dnsmessage.ClassINET, TTL: 60},
			Body:   &dnsmessage.AResource{A: [4]byte{10, 71, 0, 2}},
		}}
		answer, err := query.Pack()
		if err != nil {
			return err
		}
		if _, err := dns.WriteTo(answer, addr); err != nil {
			return err
		}
	}
	return nil
}
