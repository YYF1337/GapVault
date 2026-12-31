#!/usr/bin/env bash
set -euo pipefail
umask 077

inputs=$1
dist=$2
tools="$ANDROID_HOME/build-tools/35.0.0"
[[ "$CERT_SHA256" =~ ^[0-9a-fA-F]{64}$ ]] || { echo "Expected a SHA-256 certificate fingerprint"; exit 1; }
mkdir "$dist"
keystore=$(mktemp "$RUNNER_TEMP/gapvault.XXXXXXXX")
trap 'rm -f "$keystore"' EXIT
printf '%s' "$KEYSTORE_BASE64" | base64 --decode > "$keystore"
unset KEYSTORE_BASE64

for app in cold view; do
  input="$inputs/app-$app/build/outputs/apk/release/app-$app-release-unsigned.apk"
  apk="$dist/GapVault-$app-${GITHUB_SHA:0:12}.apk"
  "$tools/apksigner" sign --ks "$keystore" --ks-key-alias "$KEY_ALIAS" \
    --ks-pass env:STORE_PASSWORD --key-pass env:KEY_PASSWORD --v4-signing-enabled false \
    --out "$apk" "$input"
  certs=$("$tools/apksigner" verify --print-certs "$apk")
  fingerprint=$(awk '/^Signer #[0-9]+ certificate SHA-256 digest:/ {print $NF}' <<< "$certs")
  [[ "${fingerprint,,}" == "${CERT_SHA256,,}" ]] || { echo "Unexpected signer for $app"; exit 1; }
  bash .github/scripts/verify-apk.sh "$app" "$apk"
  for abi in arm64-v8a armeabi-v7a; do
    unzip -tqq "$apk" "lib/$abi/libgapvault_monero.so" "lib/$abi/libc++_shared.so"
  done
done
(cd "$dist" && sha256sum ./*.apk > SHA256SUMS)
