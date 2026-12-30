package main

import (
	"context"
	"errors"
	"net"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestAllowedTargets(t *testing.T) {
	for _, host := range []string{"youtube.com", "youtubei.googleapis.com", "googlevideo.com", "ytimg.com"} {
		for _, candidate := range []string{host, "r1.stream-1." + host, strings.ToUpper(host)} {
			if !allowedTarget(candidate + ":443") {
				t.Errorf("rejected %s", candidate)
			}
		}
	}
	for _, authority := range []string{
		"youtube.com", "youtube.com:80", "youtube.com:0443", "youtube.com:443/",
		"127.0.0.1:443", "[::1]:443", "[youtube.com]:443", ".youtube.com:443",
		"notyoutube.com:443", "evil.google.com:443", "googleapis.com:443",
		"music.youtube.com.example:443", "foo@youtube.com:443", "x..ytimg.com:443",
		"-bad.googlevideo.com:443", "bad-.googlevideo.com:443", "youtube.com.:443",
		strings.Repeat("a", 64) + ".youtube.com:443", "music.youtube.com:443?user",
	} {
		if allowedTarget(authority) {
			t.Errorf("accepted %s", authority)
		}
	}
}

func TestConnectOnly(t *testing.T) {
	for _, req := range []*http.Request{
		httptest.NewRequest("GET", "https://music.youtube.com/", nil),
		httptest.NewRequest("CONNECT", "blocked.test:443", nil),
		httptest.NewRequest("CONNECT", "music.youtube.com:443", strings.NewReader("body")),
	} {
		response := httptest.NewRecorder()
		connect(response, req, func(context.Context, string, string) (net.Conn, error) {
			t.Fatal("blocked request reached dialer")
			return nil, nil
		})
		if response.Code != http.StatusForbidden {
			t.Errorf("unexpected status %d", response.Code)
		}
	}
	req := httptest.NewRequest("CONNECT", "music.youtube.com:443", nil)
	response := httptest.NewRecorder()
	connect(response, req, func(ctx context.Context, network, address string) (net.Conn, error) {
		if _, ok := ctx.Deadline(); !ok || network != "tcp" || address != "music.youtube.com:443" {
			t.Fatal("unexpected dial")
		}
		return nil, errors.New("sensitive failure details")
	})
	if response.Code != http.StatusBadGateway || response.Body.String() != "Bad Gateway\n" {
		t.Fatal("unexpected dial failure response")
	}
}
