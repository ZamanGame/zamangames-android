package com.sanasoftware.zamangames;

import org.json.JSONObject;

/** Parses the public manifest.json of the mirror repo. Pure logic so it can be unit tested. The app never downloads cores, only tells the user a newer APK exists. */
final class UpdateCheck {
    static final String MANIFEST_URL = "https://github.com/ZamanGame/zamangames-releases/releases/download/android-latest/manifest.json";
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
}
