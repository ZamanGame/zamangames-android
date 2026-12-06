package com.sanasoftware.zamangames;

import static org.junit.Assert.*;
import org.json.JSONObject;
import org.junit.Test;

public class CoreLogicTest {
    @Test public void httpIsUpgradedToHttps() {
        assertEquals("https://example.com/a.zip", Downloads.secure("http://example.com/a.zip"));
        assertEquals("https://example.com/a.zip", Downloads.secure("  HTTP://example.com/a.zip "));
        assertEquals("https://example.com/a", Downloads.secure("https://example.com/a"));
    }
    @Test public void localTestServersAreNotUpgraded() {
        assertEquals("http://127.0.0.1:8080/a", Downloads.secure("http://127.0.0.1:8080/a"));
    }
    @Test public void onlyHttpLinksAreAccepted() {
        assertTrue(Downloads.isHttp("https://x.y/z"));
        assertFalse(Downloads.isHttp("file:///sdcard/a"));
        assertFalse(Downloads.isHttp(null));
    }
    private static String manifest(int code, String url, String sha) {
        return "{\"schema\":1,\"latest_apk\":{\"version_code\":" + code + ",\"url\":\"" + url + "\",\"sha256\":\"" + sha + "\",\"version_name\":\"x\"}}";
    }
    @Test public void newerApkFromOurRepoIsOffered() throws Exception {
        String sha = "a".repeat(64);
        JSONObject r = UpdateCheck.parse(manifest(80, "https://github.com/ZamanGame/zamangames-releases/releases/download/t/a.apk", sha), 79);
        assertTrue(r.getBoolean("newer")); assertEquals(sha, r.getString("sha256"));
    }
    @Test public void olderOrForeignApkIsRejected() throws Exception {
        String sha = "a".repeat(64);
        assertFalse(UpdateCheck.parse(manifest(79, "https://github.com/ZamanGame/x/a.apk", sha), 79).getBoolean("newer"));
        assertFalse(UpdateCheck.parse(manifest(90, "https://evil.example/a.apk", sha), 79).getBoolean("newer"));
        assertFalse(UpdateCheck.parse("not json", 79).getBoolean("newer"));
    }
    @Test public void badShaIsDropped() throws Exception {
        JSONObject r = UpdateCheck.parse(manifest(90, "https://github.com/ZamanGame/zamangames-releases/a.apk", "zz"), 79);
        assertEquals("", r.getString("sha256"));
    }
}
