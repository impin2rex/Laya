package main

import (
	"context"
	"io"
	"log"
	"net"
	"net/http"
	"strings"
	"time"

	"golang.org/x/net/netutil"
)

const (
	maxConnections = 32
	connectTimeout = 12 * time.Second
	idleTimeout    = 90 * time.Second
)

type dialContext func(context.Context, string, string) (net.Conn, error)

func allowedTarget(authority string) bool {
	host, port, err := net.SplitHostPort(authority)
	if err != nil || port != "443" || authority != host+":443" || len(host) > 253 {
		return false
	}
	for _, label := range strings.Split(host, ".") {
		if len(label) == 0 || len(label) > 63 || label[0] == '-' || label[len(label)-1] == '-' {
			return false
		}
		for _, ch := range label {
			if !(ch >= 'a' && ch <= 'z' || ch >= 'A' && ch <= 'Z' || ch >= '0' && ch <= '9' || ch == '-') {
				return false
			}
		}
	}
	host = strings.ToLower(host)
	for _, domain := range []string{"youtube.com", "youtubei.googleapis.com", "googlevideo.com", "ytimg.com"} {
		if host == domain || strings.HasSuffix(host, "."+domain) {
			return true
		}
	}
	return false
}

func serve(ctx context.Context, listener net.Listener, dial dialContext) {
	srv := &http.Server{
		Handler: http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			connect(w, r, dial)
		}),
		BaseContext:                  func(net.Listener) context.Context { return ctx },
		DisableGeneralOptionsHandler: true,
		MaxHeaderBytes:               8 << 10,
		ReadHeaderTimeout:            5 * time.Second,
		WriteTimeout:                 connectTimeout + 5*time.Second,
		ErrorLog:                     log.New(io.Discard, "", 0),
	}
	srv.SetKeepAlivesEnabled(false)
	stop := context.AfterFunc(ctx, func() { srv.Close() })
	defer stop()
	// A hijacked connection keeps its slot until the tunnel itself closes.
	_ = srv.Serve(netutil.LimitListener(listener, maxConnections))
}

func connect(w http.ResponseWriter, r *http.Request, dial dialContext) {
	if r.Method != http.MethodConnect || r.RequestURI != r.URL.Host ||
		r.ContentLength != 0 || len(r.TransferEncoding) != 0 || !allowedTarget(r.RequestURI) {
		http.Error(w, "Forbidden", http.StatusForbidden)
		return
	}
	ctx, cancel := context.WithTimeout(r.Context(), connectTimeout)
	upstream, err := dial(ctx, "tcp", r.RequestURI)
	cancel()
	if err != nil {
		http.Error(w, "Bad Gateway", http.StatusBadGateway)
		return
	}
	defer upstream.Close()
	local, buffered, err := http.NewResponseController(w).Hijack()
	if err != nil {
		return
	}
	defer local.Close()
	// HTTP no longer owns the sockets after Hijack. Close both on lease end.
	stop := context.AfterFunc(r.Context(), func() {
		local.Close()
		upstream.Close()
	})
	defer stop()
	touch := func() {
		deadline := time.Now().Add(idleTimeout)
		local.SetDeadline(deadline)
		upstream.SetDeadline(deadline)
	}
	touch()
	if _, err := io.WriteString(local, "HTTP/1.1 200 Connection Established\r\n\r\n"); err != nil {
		return
	}
	// Keep any TLS bytes read ahead with the HTTP header. Traffic in either
	// direction extends the idle timeout, including long audio responses.
	go func() {
		_, err := io.Copy(upstream, activityReader{buffered.Reader, touch})
		if writer, ok := upstream.(interface{ CloseWrite() error }); ok && err == nil {
			writer.CloseWrite()
		} else {
			upstream.Close()
		}
	}()
	_, _ = io.Copy(local, activityReader{upstream, touch})
}

type activityReader struct {
	io.Reader
	touch func()
}

func (r activityReader) Read(p []byte) (int, error) {
	n, err := r.Reader.Read(p)
	if n > 0 {
		r.touch()
	}
	return n, err
}
