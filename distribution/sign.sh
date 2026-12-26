#!/usr/bin/env bash
# Run from a trusted checkout. Never put the keystore or its password in this checkout.
# Inputs: extracted production artifact, artifact id, private PKCS12, password file.
set -euo pipefail
umask 077
dist=$(cd "$(dirname "$0")" && pwd)
inputs=$(cd "$1" && pwd)
artifact="$2"
key=$(realpath "$3")
password=$(realpath "$4")
[[ "$artifact" =~ ^[0-9]+$ ]]
[[ -f "$key" && -f "$password" ]]
[[ "$key" != "$(dirname "$dist")/"* && "$password" != "$(dirname "$dist")/"* ]]
revision=$(cat "$inputs/revision.txt")
[[ "$revision" =~ ^[a-f0-9]{40}$ ]]
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
cd "$work"
cp "$inputs/minot-unsigned.apk" minot-app.apk
unsigned=$(sha256sum minot-app.apk | cut -d' ' -f1)
git init -q
git -c core.autocrlf=false add -- minot-app.apk
# The official Android Build Tools can be supplied independently.
signer=("${ANDROID_HOME:-/opt/android-sdk}/build-tools/36.0.0/apksigner")
if [[ -n "${APKSIGNER_JAR:-}" ]]; then signer=(java -jar "$APKSIGNER_JAR"); fi
"${signer[@]}" sign --ks "$key" --ks-key-alias minot --ks-pass "file:$password" \
  --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true \
  --v4-signing-enabled false --out signed.apk minot-app.apk
"${signer[@]}" verify --verbose --print-certs signed.apk > verify.txt
cat verify.txt
cert=$(awk '/^Signer #1 certificate SHA-256 digest:/ {print $NF}' verify.txt)
test "$cert" = "$(cat "$dist/certificate.sha256")"
mv signed.apk minot-app.apk
signed=$(sha256sum minot-app.apk | cut -d' ' -f1)
# Only the public difference between the two APK files goes back to Actions.
git -c diff.mnemonicPrefix=false diff --binary --no-ext-diff --no-textconv --src-prefix=a/ --dst-prefix=b/ -- minot-app.apk > signature.patch
test "$(wc -c < signature.patch)" -le 64000
cp "$inputs/minot-unsigned.apk" minot-app.apk
git apply --binary signature.patch
echo "$signed  minot-app.apk" | sha256sum --check
printf '{"revision":"%s","artifact":%s,"unsigned":"%s","signed":"%s"}\n' \
  "$revision" "$artifact" "$unsigned" "$signed" > approved.json
cp signature.patch approved.json "$dist/"
