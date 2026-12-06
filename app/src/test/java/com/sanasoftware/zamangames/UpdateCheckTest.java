package com.sanasoftware.zamangames;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class UpdateCheckTest {
    @Test public void manifestLivesInTheSharedReleasesRepo() { assertEquals("https://github.com/ZamanGame/zamangames-releases/releases/download/android-latest/manifest.json", UpdateCheck.MANIFEST_URL); }
    static String m(int code, String url) { return "{\"schema\":1,\"latest_apk\":{\"version_name\":\"0.11.0\",\"version_code\":" + code + ",\"url\":\"" + url + "\"}}"; }
    @Test public void newerAccepted() { assertTrue(UpdateCheck.parse(m(11, "https://github.com/ZamanGame/zamangames/releases/x.apk"), 10).optBoolean("newer")); }
    @Test public void sameOrOlderIgnored() { assertFalse(UpdateCheck.parse(m(10, "https://github.com/ZamanGame/a"), 10).optBoolean("newer")); }
    @Test public void foreignUrlRejected() { assertFalse(UpdateCheck.parse(m(11, "https://evil.example/a.apk"), 10).optBoolean("newer")); assertFalse(UpdateCheck.parse(m(11, "http://github.com/ZamanGame/a"), 10).optBoolean("newer")); }
    @Test public void badJsonSilent() { assertFalse(UpdateCheck.parse("<html>", 10).optBoolean("newer")); assertFalse(UpdateCheck.parse("{\"schema\":2}", 10).optBoolean("newer")); }
    @Test public void urlKept() { assertEquals("https://github.com/ZamanGame/z", UpdateCheck.parse(m(11, "https://github.com/ZamanGame/z"), 10).optString("url")); }
    static final String LIVE = "{\"schema\":1,\"generated_at\":\"2026-11-28T20:00:00Z\",\"release_tag\":\"manifest-2026-11-28\",\"latest_apk\":{\"version_name\":\"0.11.0-alpha\",\"version_code\":11,\"url\":\"https://github.com/ZamanGame/zamangames-releases/releases\",\"notes_ar\":\"\"},\"cores\":[]}";
    @Test public void publishedManifestVsInstalledBuilds() {
        assertFalse(UpdateCheck.parse(LIVE, 14).optBoolean("newer"));   // m14 and later: already newer than the manifest
        assertFalse(UpdateCheck.parse(LIVE, 16).optBoolean("newer"));
        assertTrue(UpdateCheck.parse(LIVE, 10).optBoolean("newer"));    // an older install is offered the update
        assertTrue(UpdateCheck.parse(LIVE.replace("\"version_code\":11", "\"version_code\":99"), 16).optBoolean("newer"));  // fake higher version
    }
    @Test public void shaPassedThrough() {
        String h = "e7f8b72008bf48544eb7f97eca6b504b6690732374830cec3a14b1882718e43d";
        String man = "{\"schema\":1,\"latest_apk\":{\"version_code\":43,\"url\":\"https://github.com/ZamanGame/zamangames-releases/releases/download/m38/a.apk\",\"sha256\":\"" + h + "\"}}";
        assertEquals(h, UpdateCheck.parse(man, 41).optString("sha256"));
        assertEquals("", UpdateCheck.parse(man.replace(h, "bad"), 41).optString("sha256"));
    }
}
