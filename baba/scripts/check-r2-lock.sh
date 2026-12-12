#!/usr/bin/env bash
set -euo pipefail

# Use a short-lived read-only Cloudflare API token in this shell, never in the app or Git.
: "${CLOUDFLARE_ACCOUNT_ID:?Set CLOUDFLARE_ACCOUNT_ID}"
: "${CLOUDFLARE_API_TOKEN:?Set CLOUDFLARE_API_TOKEN}"
: "${R2_BUCKET_NAME:?Set R2_BUCKET_NAME}"
response=$(curl --silent --show-error --fail --max-time 20 \
  -H "Authorization: Bearer $CLOUDFLARE_API_TOKEN" \
  "https://api.cloudflare.com/client/v4/accounts/$CLOUDFLARE_ACCOUNT_ID/r2/buckets/$R2_BUCKET_NAME/lock")
python3 -c '
import json, sys
data = json.load(sys.stdin)
if not data.get("success"):
    sys.exit("LOCK_CHECK_FAILED")
rules = data.get("result", {}).get("rules", [])
for target in ("backups/full/", "backups/verified/"):
    covered = any(
        rule.get("enabled")
        and target.startswith(rule.get("prefix") or "")
        and rule.get("condition", {}).get("type") == "Age"
        and rule["condition"].get("maxAgeSeconds", 0) >= 604800
        for rule in rules
    )
    if not covered:
        sys.exit("LOCK_MISSING: " + target)
print("LOCK_OK: data and verification markers protected for at least 7 days")
' <<< "$response"
