package main

import (
	"bytes"
	"context"
	"encoding/binary"
	"errors"
	"io"
	"net"
	"testing"
	"time"
)

func TestFrameBoundaries(t *testing.T) {
	for _, size := range []uint32{0, 1, maxProfileBytes, maxProfileBytes + 1, ^uint32(0)} {
		var in bytes.Buffer
		binary.Write(&in, binary.BigEndian, size)
		in.Write(make([]byte, maxProfileBytes+1))
		raw, err := readProfile(&in)
		valid := size == 1 || size == maxProfileBytes
		if (err == nil) != valid || valid && len(raw) != int(size) {
			t.Fatalf("unexpected handling of size %d", size)
		}
	}
	for _, frame := range [][]byte{nil, {0, 0, 0}, {0, 0, 0, 3, 1}} {
		var out bytes.Buffer
		run(bytes.NewReader(frame), &out, nil)
		if out.String() != "ERROR PROFILE\n" {
			t.Fatal("truncated frame did not produce a single profile error")
		}
	}
}

// Keep the lease open after writing exactly one profile, like the desktop parent.
func launch(t *testing.T, data []byte, start func(context.Context, []byte) (*tunnel, error)) (io.Closer, <-chan string) {
	t.Helper()
	parent, lease := io.Pipe()
	statusReader, output := io.Pipe()
	lines := make(chan string, 2)
	go func() {
		run(parent, output, start)
		output.Close()
		parent.Close()
	}()
	go func() {
		defer statusReader.Close()
		defer close(lines)
		buf := make([]byte, 64)
		for {
			n, err := statusReader.Read(buf)
			if n > 0 {
				lines <- string(buf[:n])
			}
			if err != nil {
				return
			}
		}
	}()
	t.Cleanup(func() {
		lease.Close()
		select {
		case _, more := <-lines:
			if more {
				t.Error("helper wrote more than one status")
			}
		case <-time.After(2 * time.Second):
			t.Error("helper still running after lease closed")
		}
	})
	if err := binary.Write(lease, binary.BigEndian, uint32(len(data))); err != nil {
		t.Fatal(err)
	}
	if _, err := lease.Write(data); err != nil {
		t.Fatal(err)
	}
	return lease, lines
}

func nextStatus(t *testing.T, lines <-chan string) string {
	t.Helper()
	select {
	case line := <-lines:
		return line
	case <-time.After(5 * time.Second):
		t.Fatal("timed out waiting for helper status")
		return ""
	}
}

func TestPrivateErrors(t *testing.T) {
	_, invalid := launch(t, []byte("sensitive invalid input"), startTunnel)
	if nextStatus(t, invalid) != "ERROR PROFILE\n" {
		t.Fatal("unexpected profile diagnostic")
	}
	_, failed := launch(t, []byte("not logged"), func(context.Context, []byte) (*tunnel, error) {
		return &tunnel{close: func() {}, dial: func(context.Context, string, string) (net.Conn, error) {
			return nil, errors.New("sensitive dial details")
		}}, nil
	})
	if nextStatus(t, failed) != "ERROR CONNECT\n" {
		t.Fatal("unexpected connection diagnostic")
	}
}

func TestLeaseEndsWhileProbeIsBlocked(t *testing.T) {
	probing, resume := make(chan struct{}), make(chan struct{})
	defer close(resume)
	lease, lines := launch(t, []byte("profile"), func(context.Context, []byte) (*tunnel, error) {
		return &tunnel{close: func() {}, dial: func(ctx context.Context, network, address string) (net.Conn, error) {
			if _, ok := ctx.Deadline(); !ok || network != "tcp" || address != probeAddress {
				t.Error("unexpected readiness check")
			}
			close(probing)
			<-resume // Simulate a resolver that has not observed cancellation.
			return nil, ctx.Err()
		}}, nil
	})
	select {
	case <-probing:
	case <-time.After(time.Second):
		t.Fatal("readiness check did not start")
	}
	lease.Close()
	if nextStatus(t, lines) != "ERROR CONNECT\n" {
		t.Fatal("probe survived lease")
	}
}
