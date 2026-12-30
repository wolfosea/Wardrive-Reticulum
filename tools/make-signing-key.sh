#!/usr/bin/env bash
# Run once on your own computer (needs Java's keytool). Keep the two output files private
# and backed up: whoever has them can sign updates to your app.
set -euo pipefail
dir="$HOME/wardrive-signing"
[ -e "$dir" ] && { echo "$dir already exists, not overwriting your key"; exit 1; }
mkdir -m 700 "$dir"
openssl rand -hex 24 > "$dir/password.txt"
keytool -genkeypair -keystore "$dir/team.keystore" -alias wardrive -keyalg RSA -keysize 3072 \
  -validity 10000 -dname "CN=Wardrive Reticulum" \
  -storepass:file "$dir/password.txt" -keypass:file "$dir/password.txt"
base64 -w0 "$dir/team.keystore" > "$dir/keystore-base64.txt"
chmod 600 "$dir"/*
echo "Add these as repository secrets on GitHub:"
echo "  SIGNING_KEY_BASE64  = contents of $dir/keystore-base64.txt"
echo "  SIGNING_PASSWORD    = contents of $dir/password.txt"
