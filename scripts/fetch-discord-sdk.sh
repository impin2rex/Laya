#!/bin/sh
# Puts the Discord Social SDK's AAR where the Android build looks for it (app/libs), for CI.
#
# The SDK is proprietary (developer portal, Social SDK > Downloads) and too big for a secret, so it
# lives as a zip somewhere private (a private repo's release asset, a bucket). Secrets:
#   DISCORD_SDK_URL     where the zip is. For a GitHub release asset, the API URL:
#                       https://api.github.com/repos/OWNER/REPO/releases/assets/ID
#   DISCORD_SDK_TOKEN   optional bearer token for that URL (a fine-grained PAT, contents: read)
#   DISCORD_SDK_SHA256  the zip's checksum; required, so a swapped file never ships
# The zip may be Discord's own download or a slim one holding just discord_partner_sdk.aar.
# The release AAR is taken, never lib/debug.
#
# Usage: scripts/fetch-discord-sdk.sh
# No DISCORD_SDK_URL (forks, pull requests): prints a notice and exits 0; the build leaves Discord out.
set -eu
cd "$(dirname "$0")/.."

if [ -z "${DISCORD_SDK_URL:-}" ]; then
    echo "::notice::DISCORD_SDK_URL not set: building without Discord Rich Presence"
    exit 0
fi
: "${DISCORD_SDK_SHA256:?DISCORD_SDK_SHA256 must be set with DISCORD_SDK_URL}"

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
if [ -n "${DISCORD_SDK_TOKEN:-}" ]; then
    curl -fsSL -H "Authorization: Bearer $DISCORD_SDK_TOKEN" -H "Accept: application/octet-stream" \
        -o "$tmp/sdk.zip" "$DISCORD_SDK_URL"
else
    curl -fsSL -o "$tmp/sdk.zip" "$DISCORD_SDK_URL"
fi
echo "$DISCORD_SDK_SHA256  $tmp/sdk.zip" | shasum -a 256 -c - >/dev/null
unzip -q "$tmp/sdk.zip" -d "$tmp/x"

aar=$(find "$tmp/x" -name discord_partner_sdk.aar -not -path '*/debug/*' | head -n 1)
[ -n "$aar" ] || { echo "::error::no discord_partner_sdk.aar in the zip"; exit 1; }
mkdir -p app/libs
cp "$aar" app/libs/discord_partner_sdk.aar
echo "Discord Social SDK: app/libs/discord_partner_sdk.aar"
