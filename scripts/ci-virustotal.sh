#!/usr/bin/env bash
# Scans the built APK on VirusTotal before it is published (project rule: no release without a scan).
# Fails the build when any engine flags the file, so the workflow never publishes a flagged APK.
# Needs VT_API_KEY. Never prints the key.
set -euo pipefail
APK="${1:?usage: ci-virustotal.sh path/to/app.apk}"
: "${VT_API_KEY:?VT_API_KEY is required}"
API=https://www.virustotal.com/api/v3
SHA=$(sha256sum "$APK" | cut -d' ' -f1)

# Get the dedicated upload host first: the plain /files endpoint returns 413 for anything above ~32 MB,
# and the big-files URL works for small files too, so one path covers every APK size.
UPLOAD_URL=$(curl -fsS -m 60 -H "x-apikey: $VT_API_KEY" "$API/files/upload_url" | jq -r '.data // empty')
[ -n "$UPLOAD_URL" ] || { echo "VirusTotal did not return an upload URL"; exit 1; }

UP=$(curl -fsS -m 900 -X POST "$UPLOAD_URL" -H "x-apikey: $VT_API_KEY" -F "file=@$APK")
ID=$(echo "$UP" | jq -r '.data.id // empty')
[ -n "$ID" ] || { echo "VirusTotal upload returned no analysis id"; exit 1; }

STATUS=""
for i in $(seq 1 30); do
  R=$(curl -fsS -m 60 -H "x-apikey: $VT_API_KEY" "$API/analyses/$ID")
  STATUS=$(echo "$R" | jq -r '.data.attributes.status')
  [ "$STATUS" = "completed" ] && break
  sleep 10
done
[ "$STATUS" = "completed" ] || { echo "VirusTotal analysis did not finish (status=$STATUS)"; exit 1; }

MAL=$(echo "$R" | jq -r '.data.attributes.stats.malicious')
SUS=$(echo "$R" | jq -r '.data.attributes.stats.suspicious')
UND=$(echo "$R" | jq -r '.data.attributes.stats.undetected')
UNS=$(echo "$R" | jq -r '.data.attributes.stats."type-unsupported"')
echo "virustotal: malicious=$MAL suspicious=$SUS undetected=$UND unsupported=$UNS"
echo "virustotal_report=https://www.virustotal.com/gui/file/$SHA"
echo "vt_summary=malicious=$MAL suspicious=$SUS undetected=$UND" >> "${GITHUB_ENV:-/dev/null}"
[ "$MAL" = "0" ] && [ "$SUS" = "0" ] || { echo "VirusTotal flagged this build, refusing to publish"; exit 1; }
