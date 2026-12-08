package com.sanasoftware.zamangames;

import static org.junit.Assert.*;
import java.util.List;
import org.junit.Test;

public class CoreStoreTest {
 @org.junit.Test public void packagedPlayOverridesOldDownloadOnlyWhenPresent() {
  org.junit.Assert.assertTrue(CoreStore.preferPackaged("play", true));
  org.junit.Assert.assertFalse(CoreStore.preferPackaged("play", false));
  org.junit.Assert.assertFalse(CoreStore.preferPackaged("ppsspp", true));
 }

    @org.junit.Test public void bundledCopySkipsTheDownloadOnlyWhenTheBytesMatch() {
        org.junit.Assert.assertTrue(CoreStore.bundledMatches("aa", "aa"));
        org.junit.Assert.assertTrue(CoreStore.bundledMatches("AABB", "aabb"));
        org.junit.Assert.assertFalse(CoreStore.bundledMatches("aa", "bb"));
        org.junit.Assert.assertFalse(CoreStore.bundledMatches(null, "aa"));
        org.junit.Assert.assertFalse(CoreStore.bundledMatches("aa", null));
        org.junit.Assert.assertFalse(CoreStore.bundledMatches("", ""));
    }

    @org.junit.Test public void resumeKeepsOnlyAPlausiblePrefix() {
        org.junit.Assert.assertEquals(50L, CoreStore.resumeFrom(50, 100));
        org.junit.Assert.assertEquals(0L, CoreStore.resumeFrom(0, 100));
        org.junit.Assert.assertEquals(0L, CoreStore.resumeFrom(100, 100));   // complete: nothing to fetch
        org.junit.Assert.assertEquals(0L, CoreStore.resumeFrom(120, 100));   // longer than the file: start clean
        org.junit.Assert.assertEquals(0L, CoreStore.resumeFrom(50, 0));
    }

    @org.junit.Test public void aTimeoutIsRetryableAndAnHttpErrorIsNot() {
        org.junit.Assert.assertTrue(CoreStore.isRetryable("timeout"));
        org.junit.Assert.assertTrue(CoreStore.isRetryable("sha"));
        org.junit.Assert.assertFalse(CoreStore.isRetryable("http"));
        org.junit.Assert.assertFalse(CoreStore.isRetryable("host"));
        org.junit.Assert.assertFalse(CoreStore.isRetryable("ok"));
        org.junit.Assert.assertFalse(CoreStore.isRetryable("same"));
    }

    @org.junit.Test public void onlyTheProjectsGithubHostsMayServeACore() {
        org.junit.Assert.assertTrue(CoreStore.allowedHost("github.com"));
        org.junit.Assert.assertTrue(CoreStore.allowedHost("objects.githubusercontent.com"));
        org.junit.Assert.assertFalse(CoreStore.allowedHost("evil.example"));
        org.junit.Assert.assertFalse(CoreStore.allowedHost("github.com.evil.example"));
        org.junit.Assert.assertFalse(CoreStore.allowedHost(null));
    }

    private static final String SHA = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    private static String entry(String name, String url, String sha, long size, String abi) {
        return "{\"name\":\"" + name + "\",\"abi\":\"" + abi + "\",\"url\":\"" + url + "\",\"sha256\":\"" + sha + "\",\"size\":" + size + ",\"commit\":\"abcdef1\",\"source_url\":\"https://x\",\"license\":\"GPL\",\"systems\":[\"saturn\"]}";
    }
    private static String man(String... es) { return "{\"schema\":1,\"cores\":[" + String.join(",", es) + "]}"; }
    private static final String OK_URL = "https://github.com/ZamanGame/zamangames-releases/releases/download/cores-1/libyabause_libretro_android.so";

    @Test public void validEntryIsKept() {
        List<CoreStore.Entry> l = CoreStore.parse(man(entry("yabause", OK_URL, SHA, 1000, "arm64-v8a")));
        assertEquals(1, l.size());
        assertEquals("yabause", l.get(0).name);
        assertEquals("saturn", l.get(0).systems.get(0));
    }
    @Test public void emptyOrMissingCoresListGivesNothing() {
        assertEquals(0, CoreStore.parse("{\"schema\":1,\"cores\":[]}").size());
        assertEquals(0, CoreStore.parse("{\"schema\":1}").size());
        assertEquals(0, CoreStore.parse("not json").size());
        assertEquals(0, CoreStore.parse("{\"schema\":2,\"cores\":[" + entry("yabause", OK_URL, SHA, 1000, "arm64-v8a") + "]}").size());
    }
    @Test public void badEntriesAreDroppedNotRepaired() {
        assertEquals(0, CoreStore.parse(man(entry("yabause", "https://evil.example/x.so", SHA, 1000, "arm64-v8a"))).size());
        assertEquals(0, CoreStore.parse(man(entry("yabause", "https://github.com/ZamanGame/zamangames-releases/x.zip", SHA, 1000, "arm64-v8a"))).size());
        assertEquals(0, CoreStore.parse(man(entry("yabause", "https://github.com/ZamanGameEvil/x.so", SHA, 1000, "x86_64"))).size());
        assertEquals(0, CoreStore.parse(man(entry("yabause", OK_URL, "abc", 1000, "arm64-v8a"))).size());
        assertEquals(0, CoreStore.parse(man(entry("../evil", OK_URL, SHA, 1000, "arm64-v8a"))).size());
        assertEquals(0, CoreStore.parse(man(entry("yabause", OK_URL, SHA, 0, "arm64-v8a"))).size());
        assertEquals(0, CoreStore.parse(man(entry("yabause", OK_URL, SHA, 90L * 1024 * 1024, "arm64-v8a"))).size());
    }
    @Test public void releaseManagerFormatWithFileAndBytes() {
        String m = "{\"schema\":1,\"cores\":[{\"name\":\"snes9x\",\"file\":\"libsnes9x_libretro_android.so\",\"bytes\":3081568,\"abi\":\"arm64-v8a\",\"commit\":\"abcdef1234\",\"source_url\":\"https://github.com/libretro/snes9x\",\"sha256\":\"" + SHA + "\",\"upstream_last_modified\":\"x\",\"license\":\"Non-commercial\"}]}";
        List<CoreStore.Entry> l = CoreStore.parse(m);
        assertEquals(1, l.size());
        assertEquals("https://github.com/ZamanGame/zamangames-releases/releases/download/cores-android/libsnes9x_libretro_android.so", l.get(0).url);
        assertEquals(3081568, l.get(0).size);
        assertEquals(0, CoreStore.parse(m.replace("libsnes9x_libretro_android.so", "../x.so")).size());
    }
    @Test public void missingProvenanceDropsEntry() {
        String ok = "{\"schema\":1,\"cores\":[{\"name\":\"snes9x\",\"file\":\"libsnes9x.so\",\"bytes\":100,\"abi\":\"arm64-v8a\",\"commit\":\"abcdef1\",\"source_url\":\"https://x\",\"license\":\"GPL\",\"sha256\":\"" + SHA + "\"}]}";
        assertEquals(1, CoreStore.parse(ok).size());
        assertEquals(0, CoreStore.parse(ok.replace("\"commit\":\"abcdef1\",", "")).size());
        assertEquals(0, CoreStore.parse(ok.replace("\"abi\":\"arm64-v8a\",", "")).size());
        assertEquals(0, CoreStore.parse(ok.replace("\"license\":\"GPL\"", "\"license\":\"\"")).size());
    }
    @Test public void elfHeaderCheck() {
        byte[] ok = new byte[20]; ok[0] = 0x7f; ok[1] = 'E'; ok[2] = 'L'; ok[3] = 'F'; ok[4] = 2; ok[5] = 1; ok[16] = 3; ok[18] = (byte) 0xB7;
        assertTrue(CoreStore.isArm64Elf(ok));
        byte[] x86 = ok.clone(); x86[18] = 0x3E;
        assertFalse(CoreStore.isArm64Elf(x86));
        byte[] elf32 = ok.clone(); elf32[4] = 1;
        assertFalse(CoreStore.isArm64Elf(elf32));
        assertFalse(CoreStore.isArm64Elf("<html>not a core".getBytes()));
        assertFalse(CoreStore.isArm64Elf(null));
    }
    @Test public void installDecision() {
        CoreStore.Entry e = CoreStore.parse(man(entry("yabause", OK_URL, SHA, 1000, "arm64-v8a"))).get(0);
        assertTrue(CoreStore.needsInstall(e, null));
        assertTrue(CoreStore.needsInstall(e, "ffff"));
        assertFalse(CoreStore.needsInstall(e, SHA));
    }
    @Test public void missingCoreHasNoFallback() {
        assertNull(CoreStore.choose(null, false, "/b/libx.so", false));
        assertNull(CoreStore.choose("/d/x.so", false, "/b/libx.so", false));
        assertEquals("/b/libx.so", CoreStore.choose("/d/x.so", false, "/b/libx.so", true));
        assertEquals("/d/x.so", CoreStore.choose("/d/x.so", true, "/b/libx.so", true));
        assertEquals("/d/x.so", CoreStore.choose("/d/x.so", true, "/b/libx.so", false));
    }

    @Test public void emptyCommitOnlyWhenMarkedUnverified() {
        String base = "{\"schema\":1,\"cores\":[{\"name\":\"ppsspp\",\"file\":\"libppsspp_libretro_android.so\",\"bytes\":100,\"abi\":\"arm64-v8a\",\"commit\":\"\",%s\"source_url\":\"https://buildbot.libretro.com/x\",\"license\":\"GPL-2.0\",\"systems\":[\"psp\"],\"sha256\":\"" + SHA + "\"}]}";
        assertEquals(0, CoreStore.parse(String.format(base, "")).size());
        assertEquals(0, CoreStore.parse(String.format(base, "\"commit_verified\":true,")).size());
        assertEquals(1, CoreStore.parse(String.format(base, "\"commit_verified\":false,")).size());
    }

    @Test public void liveMirrorSnapshotIsFullyAccepted() throws Exception {
        String j = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(CoreStoreTest.class.getResource("/cores-live-snapshot.json").toURI())), "UTF-8");
        int listed = new org.json.JSONObject(j).getJSONArray("cores").length();
        java.util.List<CoreStore.Entry> got = CoreStore.parse(j);
        assertEquals("every mirror entry passes the app's checks", listed, got.size());
        java.util.Set<String> n = new java.util.HashSet<>(); for (CoreStore.Entry e : got) n.add(e.name);
        assertTrue(n.contains("play") && n.contains("dolphin") && n.contains("yabause") && n.contains("rpcs3"));
    }
}
