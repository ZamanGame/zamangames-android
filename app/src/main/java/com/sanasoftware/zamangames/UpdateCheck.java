package com.sanasoftware.zamangames;

import org.json.JSONObject;

/** Parses the public manifest.json of the mirror repo. Pure logic so it can be unit tested. The app never downloads cores, only tells the user a newer APK exists. */
final class UpdateCheck {
    /** Fast host first: GitHub Pages serves the same manifest from a CDN (see docs/update-manifest-host.md). */
    static final String MANIFEST_URL_FAST = "https://zamangame.github.io/android/manifest.json";
    /** The original GitHub release asset, kept as the fallback. */
    static final String MANIFEST_URL = "https://github.com/ZamanGame/zamangames-releases/releases/download/android-latest/manifest.json";
    static final String[] MANIFEST_URLS = {MANIFEST_URL_FAST, MANIFEST_URL};
    /** Which host answered the last successful fetch, for the log line. */
    static volatile String lastHost = "";
    static final String URL_PREFIX = "https://github.com/ZamanGame/";
    private UpdateCheck() { }

    /** Returns {"newer":true,"name":..,"url":..,"notes":..} when the manifest offers a higher versionCode with a safe URL, else {"newer":false}. */
    static JSONObject parse(String manifest, int currentCode) {
        JSONObject no = new JSONObject();
        try {
            no.put("newer", false);
            JSONObject m = new JSONObject(manifest);
            if (m.optInt("schema", 0) != 1) return no;
            JSONObject a = m.optJSONObject("latest_apk");
            if (a == null) return no;
            int code = a.optInt("version_code", 0);
            String url = a.optString("url", "");
            // Always carry what the manifest says, so "not newer" can be told apart from "manifest not understood" in the log.
            no.put("code", code).put("name", a.optString("version_name", ""));
            if (code <= currentCode || !url.startsWith(URL_PREFIX) || url.length() > 600) return no;
            return new JSONObject().put("newer", true).put("code", code).put("name", a.optString("version_name", "")).put("url", url)
                .put("sha256", a.optString("sha256", "").toLowerCase(java.util.Locale.ROOT).matches("[0-9a-f]{64}") ? a.optString("sha256").toLowerCase(java.util.Locale.ROOT) : "")
                .put("notes", a.optString("notes_ar", "").length() > 600 ? "" : a.optString("notes_ar", ""))
                .put("size", a.optLong("size_bytes", 0));
        } catch (Exception e) {
            return no;
        }
    }

    /** One attempt: the fast host first, the GitHub asset second, in the same attempt. Returns the JSON body, or null. */
    static String fetch(int timeoutMs) {
        for (String url : MANIFEST_URLS) {
            String body = fetchOne(url, timeoutMs);
            if (body != null) { lastHost = url.contains("github.io") ? "pages" : "github"; return body; }
        }
        lastHost = "";
        return null;
    }

    /** A single URL with its own timeouts. Returns the JSON body, or null on any failure or a non-JSON body. */
    static String fetchOne(String url, int timeoutMs) {
        try {
            java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            c.setConnectTimeout(timeoutMs); c.setReadTimeout(timeoutMs);
            c.setInstanceFollowRedirects(true); c.setUseCaches(false);
            c.setRequestProperty("Cache-Control", "no-cache");
            if (c.getResponseCode() != 200) return null;
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            try (java.io.InputStream in = c.getInputStream()) {
                byte[] buf = new byte[4096]; int n, tot = 0;
                while ((n = in.read(buf)) > 0) { tot += n; if (tot > 200_000) return null; bo.write(buf, 0, n); }
            }
            String body = bo.toString("UTF-8");
            // A 200 with an HTML error page or a rate limit notice is not a manifest.
            return body.trim().startsWith("{") ? body : null;
        } catch (Exception e) {
            return null;
        }
    }
}
