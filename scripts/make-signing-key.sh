#!/usr/bin/env bash
# Creates signing/release.jks and signing/keystore.properties (both gitignored). Never prints the password.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p signing
if [ -f signing/release.jks ]; then echo "signing/release.jks already exists; not overwriting"; exit 0; fi
PW=$(openssl rand -hex 16)
keytool -genkeypair -keystore signing/release.jks -storetype PKCS12 -alias songhome \
  -keyalg RSA -keysize 2048 -validity 10000 -storepass "$PW" -keypass "$PW" \
  -dname "CN=Song Home, O=Song Home, C=JO" >/dev/null
umask 077
cat > signing/keystore.properties <<EOP
storeFile=release.jks
storePassword=$PW
keyAlias=songhome
keyPassword=$PW
EOP
echo "Created signing/release.jks and signing/keystore.properties"
