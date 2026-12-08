# Where the in-app update manifest lives

The app checks for updates by reading a small JSON manifest. It used to read only the GitHub release
asset `android-latest/manifest.json`. That host (`release-assets.githubusercontent.com`) measured
14.7 s and 34.7 s per fetch from real devices in Egypt, and once returned HTTP 502, so the check
often failed and users stayed on old versions.

## Where it is now

| Order | URL | Host | Notes |
| --- | --- | --- | --- |
| 1 | https://zamangame.github.io/android/manifest.json | GitHub Pages (Fastly CDN) | fast host, about 0.06 s time to first byte |
| 2 | https://github.com/ZamanGame/zamangames-releases/releases/download/android-latest/manifest.json | GitHub release asset | fallback, same file |

Both are the same bytes: `scripts/ci-publish.sh` writes the manifest to the release asset and to
`ZamanGame/zamangame.github.io` at `android/manifest.json` in one run, so they cannot drift.
The app tries the fast host first, and if it gets anything other than HTTP 200 or a body that is not
a JSON object, it tries the GitHub asset inside the same attempt (`UpdateCheck.fetch`).

Cost: GitHub Pages on a public repository is free, no card, no quota this traffic can reach.

## How to revert

Set `MANIFEST_URLS` in `app/src/main/java/com/sanasoftware/zamangames/UpdateCheck.java` to
`{MANIFEST_URL}` only, rebuild, and bump the version. Nothing else depends on the Pages copy; leaving
it published is harmless. To stop publishing it, delete the block in `scripts/ci-publish.sh` that
writes `android/manifest.json` to the site repo.

## Cache

Both the open-app check and the background worker keep the last manifest that worked for 7 days and
fall back to it when the network fails, so a slow host never hides an update that was already seen.
