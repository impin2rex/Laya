#!/bin/sh
# Builds native/wgproxy (wireguard-go on a userspace network stack, behind an HTTP proxy on loopback) into
# iosApp/Vendor/Wgproxy.xcframework with gomobile. Wired as XcodeGen's preGenCommand beside fetch-cast-sdk.sh, so local
# builds and CI both run it. Needs Go 1.23+ and network access to the Go module proxy; no Go, no tunnel (the app still
# builds, the build says so, and Swift's `import Wgproxy` is the part that then fails).
set -eu
cd "$(dirname "$0")/.."
SRC=../native/wgproxy
OUT=Vendor/Wgproxy.xcframework
# Rebuilt only when the Go sources change.
sum=$(cat "$SRC"/*.go | shasum -a 256 | cut -d' ' -f1)
[ -f "$OUT/.src-$sum" ] && exit 0
command -v go >/dev/null 2>&1 || { echo "error: Go is not installed; the WireGuard tunnel cannot be built (brew install go)" >&2; exit 1; }

cd "$SRC"
# go.sum is not committed: resolve the dependencies now (wireguard-go, x/mobile) at their latest tagged state.
go get golang.zx2c4.com/wireguard@latest golang.org/x/mobile/bind@latest
go mod tidy
# The proxy and the .conf parser are plain Go: run their tests on the build host first.
go test ./...
GOBIN="$(pwd)/.bin" go install golang.org/x/mobile/cmd/gomobile@latest
GOBIN="$(pwd)/.bin" go install golang.org/x/mobile/cmd/gobind@latest
export PATH="$(pwd)/.bin:$PATH"
gomobile init
cd - >/dev/null

rm -rf "$OUT" && mkdir -p Vendor
# Device only (arm64): Laya's IPA is for a phone, and the simulator slice would double the build.
(cd "$SRC" && gomobile bind -target=ios/arm64 -iosversion=16.0 -o "$OLDPWD/$OUT" .)
touch "$OUT/.src-$sum"
