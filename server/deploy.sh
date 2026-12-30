#!/usr/bin/env bash
# Run by GitHub Actions. Deploys the map and prints nothing secret.
set -euo pipefail
: "${CLOUDFLARE_API_TOKEN:?}" "${CLOUDFLARE_ACCOUNT_ID:?}" "${ADMIN_CODE:?}"
[ "${#ADMIN_CODE}" -ge 8 ] || { echo "The admin code needs 8 or more characters" >&2; exit 1; }
cd "$(dirname "$0")"

name=wardrive-reticulum
find_db() {
  npx wrangler d1 list --json | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{const f=JSON.parse(s).find(d=>d.name===process.argv[1]);if(f)console.log(f.uuid)})' "$name"
}
id="$(find_db)"
if [ -z "$id" ]; then
  npx wrangler d1 create "$name" >/dev/null
  id="$(find_db)"
fi
[ -n "$id" ] || { echo "Could not create the database" >&2; exit 1; }
DB_ID="$id" node <<'JS'
const fs = require("fs");
const key = '"database_name": "wardrive-reticulum"';
const config = fs.readFileSync("wrangler.jsonc", "utf8");
if (!config.includes(key)) throw new Error("database entry not found in wrangler.jsonc");
fs.writeFileSync("wrangler.ci.jsonc", config.replace(key, `${key}, "database_id": "${process.env.DB_ID}"`));
JS

npx wrangler deploy --config wrangler.ci.jsonc
printf '%s' "$ADMIN_CODE" | npx wrangler secret put ADMIN_CODE --config wrangler.ci.jsonc

sub="$(curl -fsS -H "Authorization: Bearer $CLOUDFLARE_API_TOKEN" \
  "https://api.cloudflare.com/client/v4/accounts/$CLOUDFLARE_ACCOUNT_ID/workers/subdomain" |
  node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>console.log(JSON.parse(s).result?.subdomain||""))')"
[ -n "$sub" ] || { echo "No workers.dev subdomain yet: open Workers & Pages in Cloudflare once, then re-run" >&2; exit 1; }
url="https://$name.$sub.workers.dev"
echo "Map: $url"
if [ -n "${GITHUB_OUTPUT:-}" ]; then echo "url=$url" >> "$GITHUB_OUTPUT"; fi
if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then echo "Shared map: $url" >> "$GITHUB_STEP_SUMMARY"; fi
