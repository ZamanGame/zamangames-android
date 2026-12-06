#!/usr/bin/env bash
# Last step of an Android release publish, after the assets are uploaded and verified: tells the site repo to regenerate its release data.
# Token (write access to the site repo, NOT the releases repo token) comes from ZG_SITE_TOKEN_FILE (a path) or ZG_SITE_TOKEN. Never printed.
set -euo pipefail
TOK="${ZG_SITE_TOKEN:-}"; [ -z "$TOK" ] && [ -n "${ZG_SITE_TOKEN_FILE:-}" ] && TOK="$(cat "$ZG_SITE_TOKEN_FILE")"
[ -n "$TOK" ] || { echo "notify-site: no token (ZG_SITE_TOKEN_FILE)"; exit 1; }
code=$(curl -s -m 20 -o /dev/null -w '%{http_code}' -X POST -H "Authorization: Bearer $TOK" -H "Accept: application/vnd.github+json" \
  https://api.github.com/repos/ZamanGame/zamangame.github.io/dispatches -d '{"event_type":"release-published"}')
[ "$code" = "204" ] && echo "notify-site: dispatched (204)" || { echo "notify-site: failed HTTP $code"; exit 1; }
