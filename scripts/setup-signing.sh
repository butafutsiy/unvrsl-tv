#!/usr/bin/env bash
# Run once on your own computer, never in a public CI job.
set -euo pipefail
umask 077
repo=butafutsiy/unvrsl-tv
for tool in gh keytool openssl base64; do command -v "$tool" >/dev/null || { echo "Missing: $tool"; exit 1; }; done
gh auth status
existing="$(gh secret list --repo "$repo" --json name --jq '.[].name')"
if printf '%s\n' "$existing" | grep -Eq '^UNVRSL_(KEYSTORE_B64|STORE_PASSWORD|KEY_ALIAS|KEY_PASSWORD)$'; then
  echo "Signing secrets already exist. Refusing to replace them. Use the original key."
  exit 1
fi
dir="${HOME}/.unvrsl-tv-signing"
if [ -e "$dir" ]; then echo "Signing folder already exists: $dir. Refusing to overwrite."; exit 1; fi
mkdir -m 700 "$dir"
export UNVRSL_LOCAL_PASSWORD="$(openssl rand -hex 24)"
printf '%s\n' "$UNVRSL_LOCAL_PASSWORD" > "$dir/password.txt"
keytool -genkeypair -storetype PKCS12 -keystore "$dir/unvrsl-release.p12" -alias unvrsl-tv -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=UNVRSL TV' -storepass:env UNVRSL_LOCAL_PASSWORD -keypass:env UNVRSL_LOCAL_PASSWORD
base64 < "$dir/unvrsl-release.p12" | tr -d '\r\n' | gh secret set UNVRSL_KEYSTORE_B64 --repo "$repo"
printf '%s' "$UNVRSL_LOCAL_PASSWORD" | gh secret set UNVRSL_STORE_PASSWORD --repo "$repo"
printf '%s' 'unvrsl-tv' | gh secret set UNVRSL_KEY_ALIAS --repo "$repo"
printf '%s' "$UNVRSL_LOCAL_PASSWORD" | gh secret set UNVRSL_KEY_PASSWORD --repo "$repo"
unset UNVRSL_LOCAL_PASSWORD
echo "Signing secrets configured. Keep an encrypted backup of $dir (outside Git)."
echo "After the debug build succeeds, tag the verified commit v0.6.0 and push the tag to trigger the signed release."
