#!/usr/bin/env bash
# Publishes a built release APK to ZamanGame/zamangames-releases and refreshes the in-app update
# manifest (android-latest/manifest.json). Run by .github/workflows/android-release.yml.
# Needs GH_TOKEN with repo write on the releases repo. Never prints the token or any secret.
set -euo pipefail
APK="${1:?usage: ci-publish.sh path/to/app-full-release.apk}"
REPO="${RELEASES_REPO:-ZamanGame/zamangames-releases}"
: "${GH_TOKEN:?GH_TOKEN is required}"
API="https://api.github.com/repos/$REPO"
AUTH="Authorization: token $GH_TOKEN"
ACCEPT="Accept: application/vnd.github+json"

VERSION_NAME=$(grep -oE "versionName '[^']+'" app/build.gradle | head -1 | cut -d"'" -f2)
VERSION_CODE=$(grep -oE "versionCode [0-9]+" app/build.gradle | head -1 | awk '{print $2}')
[ -n "$VERSION_NAME" ] && [ -n "$VERSION_CODE" ] || { echo "cannot read version from app/build.gradle"; exit 1; }

TAG="android-$VERSION_NAME"
BASE_NAME="${VERSION_NAME%%-*}"          # 0.47.53-alpha -> 0.47.53
ASSET="zamangames-$BASE_NAME.apk"
URL="https://github.com/$REPO/releases/download/$TAG/$ASSET"
SHA=$(sha256sum "$APK" | cut -d' ' -f1)
SIZE=$(stat -c %s "$APK")
# User-facing Arabic notes: what the user reads before pressing تحديث, so plain Egyptian Arabic about what
# changed for him. Source: release-notes/<versionName>.md, up to 3 "- " points joined with " + ".
# The commit subject is only a fallback and it is usually technical, so it is never the preferred source.
NOTES=""
NOTES_FILE="release-notes/$VERSION_NAME.md"
if [ -f "$NOTES_FILE" ]; then
  NOTES=$(grep -E '^- ' "$NOTES_FILE" | head -3 | sed -E 's/^- //' | awk 'NR>1{printf " + "}{printf "%s", $0}')
fi
if [ -z "$NOTES" ]; then
  NOTES=$(git log -1 --pretty=%s | sed -E 's/^[0-9][0-9.]*(-[a-z]+)? \(versionCode [0-9]+\): //')
  echo "warning: no $NOTES_FILE, falling back to the commit subject (write the release-notes file instead)"
fi

echo "publishing $VERSION_NAME (versionCode $VERSION_CODE) size=$SIZE sha256=$SHA"

REL_ID=$(curl -fsS -H "$AUTH" -H "$ACCEPT" "$API/releases/tags/$TAG" 2>/dev/null | jq -r '.id // empty' || true)
if [ -n "${REL_ID:-}" ]; then
  # A version is published once. Re-running the workflow for a commit that did not bump the version
  # must not swap the published file under the same version number.
  echo "release $TAG already published ($REL_ID), nothing to do (bump versionCode/versionName to release)"
  exit 0
fi
# make_latest:"false" above: this repo also publishes the Windows app, and an Android publish must never
# take over the repo's releases/latest link. The manifest and the push Worker are the Android update path,
# so nothing here needs the "latest release" badge.
if [ -z "${REL_ID:-}" ]; then
  REL_ID=$(jq -nc --arg t "$TAG" --arg n "$VERSION_NAME (versionCode $VERSION_CODE)" \
      --arg b "$VERSION_NAME (versionCode $VERSION_CODE)"$'\n\n'"- $NOTES" \
      '{tag_name:$t, name:$n, body:$b, target_commitish:"main", prerelease:false, draft:false, make_latest:"false"}' \
    | curl -fsS -X POST -H "$AUTH" -H "$ACCEPT" -H 'Content-Type: application/json' --data-binary @- "$API/releases" \
    | jq -r '.id')
  echo "created release $TAG ($REL_ID)"
else
  echo "release $TAG already exists ($REL_ID), replacing its APK asset"
  curl -fsS -H "$AUTH" -H "$ACCEPT" "$API/releases/$REL_ID/assets" \
    | jq -r --arg a "$ASSET" '.[] | select(.name==$a) | .id' \
    | while read -r id; do [ -n "$id" ] && curl -fsS -X DELETE -H "$AUTH" "$API/releases/assets/$id" > /dev/null; done
fi

curl -fsS -X POST -H "$AUTH" -H 'Content-Type: application/vnd.android.package-archive' \
  --data-binary @"$APK" "https://uploads.github.com/repos/$REPO/releases/$REL_ID/assets?name=$ASSET" > /dev/null
echo "uploaded $ASSET"

# In-app update manifest: patch the existing one so any other fields survive.
LATEST_ID=$(curl -fsS -H "$AUTH" -H "$ACCEPT" "$API/releases/tags/android-latest" | jq -r '.id')
curl -fsSL "https://github.com/$REPO/releases/download/android-latest/manifest.json" -o /tmp/manifest-old.json 2>/dev/null \
  || echo '{"schema":1,"cores":[]}' > /tmp/manifest-old.json
jq --arg rt "$TAG" --arg vn "$VERSION_NAME" --argjson vc "$VERSION_CODE" \
   --arg url "$URL" --arg sha "$SHA" --arg notes "$NOTES" --argjson sz "$SIZE" \
   '.schema = (.schema // 1)
    | .generated_at = (now | todate)
    | .release_tag = $rt
    | .latest_apk = {version_name:$vn, version_code:$vc, url:$url, sha256:$sha, notes_ar:$notes, size_bytes:$sz}
    | .cores = (.cores // [])' /tmp/manifest-old.json > /tmp/manifest-new.json

curl -fsS -H "$AUTH" -H "$ACCEPT" "$API/releases/$LATEST_ID/assets" \
  | jq -r '.[] | select(.name=="manifest.json") | .id' \
  | while read -r id; do [ -n "$id" ] && curl -fsS -X DELETE -H "$AUTH" "$API/releases/assets/$id" > /dev/null; done
curl -fsS -X POST -H "$AUTH" -H 'Content-Type: application/json' \
  --data-binary @/tmp/manifest-new.json \
  "https://uploads.github.com/repos/$REPO/releases/$LATEST_ID/assets?name=manifest.json" > /dev/null
echo "manifest updated"

# Fast host for the same manifest: GitHub Pages serves it from a CDN, far quicker than the
# release-asset host from real devices. See docs/update-manifest-host.md.
SITE_REPO_MAN="${SITE_REPO:-ZamanGame/zamangame.github.io}"
MAN_B64=$(base64 -w0 /tmp/manifest-new.json)
MAN_SHA=$(curl -s -H "$AUTH" -H "$ACCEPT" "https://api.github.com/repos/$SITE_REPO_MAN/contents/android/manifest.json" | jq -r '.sha // empty')
if [ -n "${MAN_SHA:-}" ]; then
  jq -nc --arg m "$MAN_B64" --arg s "$MAN_SHA" '{message:"manifest: update for release", content:$m, sha:$s, branch:"main"}' \
    | curl -fsS -X PUT -H "$AUTH" -H "$ACCEPT" -H 'Content-Type: application/json' --data-binary @- \
      "https://api.github.com/repos/$SITE_REPO_MAN/contents/android/manifest.json" > /dev/null \
    && echo "manifest published to pages"
else
  jq -nc --arg m "$MAN_B64" '{message:"manifest: first publish", content:$m, branch:"main"}' \
    | curl -fsS -X PUT -H "$AUTH" -H "$ACCEPT" -H 'Content-Type: application/json' --data-binary @- \
      "https://api.github.com/repos/$SITE_REPO_MAN/contents/android/manifest.json" > /dev/null \
    && echo "manifest published to pages (new file)"
fi

# The site follows a release the moment it is published: a repository_dispatch makes the site's
# own workflow rewrite the download buttons immediately instead of waiting for its hourly sweep.
SITE_REPO="${SITE_REPO:-ZamanGame/zamangame.github.io}"
curl -fsS -X POST -H "$AUTH" -H "$ACCEPT" -H 'Content-Type: application/json' \
  --data-binary "$(jq -nc --arg t "$TAG" '{event_type:"release-published",client_payload:{tag:$t}}')" \
  "https://api.github.com/repos/$SITE_REPO/dispatches" > /dev/null \
  && echo "site dispatch sent" || echo "warning: site dispatch failed (the hourly sweep will still catch it)"

# Update notification. The Cloudflare Worker zamangames-push sends the FCM message to the zg_updates
# topic when the published manifest shows a version the Worker has not announced yet. The shared key
# never lives in this repo: pass ZG_PUSH_KEY, or ZG_PUSH_KEY_FILE pointing at a file holding it.
PUSH_URL="${ZG_PUSH_URL:-https://zamangames-push.zamangames-eg.workers.dev}"
PUSH_KEY="${ZG_PUSH_KEY:-}"
if [ -z "$PUSH_KEY" ] && [ -n "${ZG_PUSH_KEY_FILE:-}" ] && [ -f "${ZG_PUSH_KEY_FILE:-}" ]; then
  PUSH_KEY=$(tr -d '\r\n' < "$ZG_PUSH_KEY_FILE")
fi
if [ -n "$PUSH_KEY" ]; then
  PUSH_RES=$(curl -sS -m 30 -H "x-push-key: $PUSH_KEY" "$PUSH_URL/check" 2>&1 || echo '{"error":"request failed"}')
  echo "push: $PUSH_RES"
else
  echo "warning: ZG_PUSH_KEY not set, so no update notification was sent (scripts/ci-push.js can send it by hand)"
fi

# marks that this run actually published, so the push step knows whether to announce
if [ -n "${RUNNER_TEMP:-}" ]; then : > "$RUNNER_TEMP/zg-published"; fi
echo "release_url=https://github.com/$REPO/releases/tag/$TAG"
echo "apk_url=$URL"
echo "sha256=$SHA"
echo "size_bytes=$SIZE"
echo "build_seconds=${BUILD_SECONDS:-unknown}"
