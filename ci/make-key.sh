#!/usr/bin/env bash
# One-time setup: makes Vaasi's private signing key, locked with RELEASE_KEY_PASSWORD, and the
# record, signed by the old public key, that this one takes over (so phones update in place).
set -euo pipefail
apksigner="$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)/apksigner"
[ ! -e signing/release.p12 ] || { echo "The key already exists; phones couldn't update to a build signed with another."; exit 1; }
keytool -genkeypair -keystore signing/release.p12 -storetype PKCS12 -alias vaasi \
  -keyalg RSA -keysize 4096 -validity 36500 -dname "CN=Vaasi" -storepass:env RELEASE_KEY_PASSWORD
"$apksigner" rotate --out signing/rotation.lineage \
  --old-signer --ks signing/sideload.keystore --ks-key-alias vaasi --ks-pass pass:vaasi1 \
  --new-signer --ks signing/release.p12 --ks-key-alias vaasi --ks-pass env:RELEASE_KEY_PASSWORD
