#!/usr/bin/env bash
# Builds an unsigned (ad-hoc signed) Laya IPA for sideloading.
# Usage: scripts/build-ios-ipa.sh 1.9.6
set -euo pipefail
V="${1:?usage: $0 <version>}"
cd "$(dirname "$0")/.."
export JAVA_HOME="$(/usr/libexec/java_home -v 21)"

# Link the Kotlin framework first with a bigger heap: the release link OOMs at
# the 4 GB set in gradle.properties. Xcode's Gradle step then finds it up to date.
./gradlew --stop >/dev/null
./gradlew :sharedUi:linkReleaseFrameworkIosArm64 \
  -Dorg.gradle.jvmargs="-Xmx6g -Dfile.encoding=UTF-8 -Djava.net.preferIPv4Stack=true"

# HiRes-Nightly, from the environment or local.properties — as the Android build reads it.
prop() { local v="${!1:-}"; [ -n "$v" ] || v="$(grep -E "^$1=" local.properties 2>/dev/null | cut -d= -f2- || true)"; printf '%s' "$v"; }

# The project from project.yml, as CI makes it; and no leftover app: an incremental build
# never deletes a resource that was taken out of the project, so it would ship in the IPA.
(cd iosApp && xcodegen generate --quiet)
APP=build/dd/Build/Products/Release-iphoneos/Laya.app
rm -rf "$APP"

xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -configuration Release \
  -sdk iphoneos -destination 'generic/platform=iOS' -derivedDataPath build/dd \
  MARKETING_VERSION="$V" NIGHTLY_URL="$(prop NIGHTLY_URL)" NIGHTLY_TOKEN="$(prop NIGHTLY_TOKEN)" \
  NIGHTLY_UA="$(prop NIGHTLY_UA)" CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY="" build

find "$APP" -type d -empty -delete
for f in "$APP"/Frameworks/*.framework; do codesign --force --sign - --timestamp=none "$f"; done
codesign --force --sign - --timestamp=none --generate-entitlement-der \
  --entitlements iosApp/LayaWidgets/LayaWidgets.entitlements "$APP/PlugIns/LayaWidgets.appex"
codesign --force --sign - --timestamp=none --generate-entitlement-der \
  --entitlements iosApp/iosApp/iosApp.entitlements "$APP"

rm -rf build/ipa && mkdir -p build/ipa/Payload && cp -R "$APP" build/ipa/Payload/
# zip adds to an existing archive, so a file gone from the app would stay in the IPA.
rm -f "build/Laya-$V-ios.ipa"
(cd build/ipa && zip -qry "../Laya-$V-ios.ipa" Payload)
echo "Built build/Laya-$V-ios.ipa"
