#!/usr/bin/env bash
# Re-signs the AGP release APK with apksigner using signing/keystore.properties (gitignored), with APK
# signature schemes v1 AND v2. AGP skips v1 for minSdk >= 24 whatever enableV1Signing says, so this script
# is the release signing step. Writes dist/SongHome-v<version>.apk and updates only its own line in dist/SHA256SUMS.txt.
# Never prints a password: they reach apksigner through environment variables only.
#
# Usage: ./gradlew assembleRelease && scripts/sign-release.sh [version]   (default: versionName without ".0")
set -euo pipefail
cd "$(dirname "$0")/.."

PROPS=signing/keystore.properties
[ -f "$PROPS" ] || { echo "missing $PROPS (run scripts/make-signing-key.sh)" >&2; exit 1; }
prop() { grep -E "^$1=" "$PROPS" | head -n1 | cut -d= -f2-; }

SDK="${ANDROID_HOME:-/opt/android-sdk}"
BT="$(ls -d "$SDK"/build-tools/* | sort -V | tail -n1)"
APKSIGNER="$BT/apksigner"
ZIPALIGN="$BT/zipalign"

IN=app/build/outputs/apk/release/app-release.apk
[ -f "$IN" ] || { echo "missing $IN (run ./gradlew assembleRelease)" >&2; exit 1; }

VERSION="${1:-$(grep -E 'versionName *= *"' app/build.gradle.kts | head -n1 | sed -E 's/.*"([^"]+)".*/\1/; s/\.0$//')}"
OUT="dist/SongHome-v$VERSION.apk"
mkdir -p dist
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

"$ZIPALIGN" -f -p 4 "$IN" "$TMP/aligned.apk"

SONGHOME_KS_PASS="$(prop storePassword)" SONGHOME_KEY_PASS="$(prop keyPassword)" \
  "$APKSIGNER" sign \
    --ks "signing/$(prop storeFile)" \
    --ks-key-alias "$(prop keyAlias)" \
    --ks-pass env:SONGHOME_KS_PASS \
    --key-pass env:SONGHOME_KEY_PASS \
    --min-sdk-version 18 \
    --v1-signing-enabled true \
    --v2-signing-enabled true \
    --v3-signing-enabled false \
    --out "$TMP/signed.apk" \
    "$TMP/aligned.apk"

# v1 (JAR) verification lists META-INF metadata files that JAR signing never covers (library version
# stamps, ServiceLoader entries); they are expected, so only those lines are filtered out (pipefail still stops on a failed verify).
"$APKSIGNER" verify --min-sdk-version 18 "$TMP/signed.apk" 2>&1 \
  | { grep -v -E '^WARNING: META-INF/.* not protected by signature' || true; }
mv "$TMP/signed.apk" "$OUT"
rm -f "$OUT.idsig"
# Replace (or add) only this APK's line; keep the lines of other versions.
(cd dist && {
  NAME="$(basename "$OUT")"
  NEW="$(sha256sum "$NAME")"
  if [ -f SHA256SUMS.txt ]; then
    { grep -v -F -- "  $NAME" SHA256SUMS.txt || true; echo "$NEW"; } | sort -k2 > SHA256SUMS.tmp
  else
    echo "$NEW" > SHA256SUMS.tmp
  fi
  mv SHA256SUMS.tmp SHA256SUMS.txt
})
echo "Signed $OUT"
cat dist/SHA256SUMS.txt
