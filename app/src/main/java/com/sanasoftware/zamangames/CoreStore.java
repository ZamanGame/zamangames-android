package com.sanasoftware.zamangames;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Cores downloaded after install (missing ones, or newer builds of the bundled ones). Source is only the manifest.json "cores" list of the ZamanGame mirror.
 * Every file is checked (size cap, sha256 from the manifest, 64-bit ARM ELF header) before it is stored read-only in filesDir/cores. The bundled core
 * stays as the fallback, so a bad download or a core that crashes can never leave the user without a working one. No BIOS or ROM is ever fetched; the only firmware is PS3's official PS3UPDAT.PUP, fetched by Ps3Firmware straight from Sony.
 * The Play flavor never downloads code.
 */
final class CoreStore {
    static final String ABI = "arm64-v8a";
    /** Fixed (non-latest) release that holds only the core files and cores.json, so APK releases never move it. */
    static final String CORES_BASE = "https://github.com/ZamanGame/zamangames-releases/releases/download/cores-android/";
    static final String CORES_URL = CORES_BASE + "cores.json";
    static final long MAX_SIZE = 80L * 1024 * 1024;
    private static final Pattern NAME = Pattern.compile("[a-z0-9_]{2,40}");
    private static final Pattern SHA = Pattern.compile("[0-9a-f]{64}");
    private CoreStore() { }

    static final class Entry {
        final String name, url, sha256; final long size; final List<String> systems;
        Entry(String name, String url, String sha256, long size, List<String> systems) { this.name = name; this.url = url; this.sha256 = sha256; this.size = size; this.systems = systems; }
    }

    /** Valid entries of manifest.cores. Anything with a bad name, ABI, URL, sha or size is dropped, never repaired. */
    static List<Entry> parse(String manifest) {
        List<Entry> out = new ArrayList<>();
        try {
            JSONObject m = new JSONObject(manifest);
            if (m.optInt("schema", 0) != 1) return out;
            JSONArray a = m.optJSONArray("cores");
            if (a == null) return out;
            for (int i = 0; i < a.length() && i < 40; i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                String name = o.optString("name", ""), url = o.optString("url", ""), sha = o.optString("sha256", "").toLowerCase(Locale.ROOT);
                if (url.isEmpty() && o.optString("file", "").matches("lib[a-z0-9_]{2,60}\\.so")) url = CORES_BASE + o.optString("file");
                long size = o.optLong("bytes", o.optLong("size", 0));
                if (!NAME.matcher(name).matches() || !ABI.equals(o.optString("abi", "")) || !(o.optString("commit", "").matches("[0-9a-f]{7,40}") || (o.optString("commit", "").isEmpty() && o.has("commit_verified") && !o.optBoolean("commit_verified", true))) || !o.optString("source_url", "").startsWith("https://") || o.optString("license", "").trim().isEmpty() || !SHA.matcher(sha).matches()) continue;
                if (!url.startsWith(UpdateCheck.URL_PREFIX) || url.length() > 600 || !url.endsWith(".so")) continue;
                if (size <= 0 || size > MAX_SIZE) continue;
                List<String> sys = new ArrayList<>();
                JSONArray sa = o.optJSONArray("systems");
                if (sa != null) for (int k = 0; k < sa.length(); k++) { String s = sa.optString(k, ""); if (NAME.matcher(s).matches()) sys.add(s); }
                out.add(new Entry(name, url, sha, size, sys));
            }
        } catch (Exception e) { return new ArrayList<>(); }
        return out;
    }

    /** 64-bit little-endian ELF for AArch64 (EM_AARCH64 = 183), shared object. */
    static boolean isArm64Elf(byte[] h) {
        return h != null && h.length >= 20 && h[0] == 0x7f && h[1] == 'E' && h[2] == 'L' && h[3] == 'F' && h[4] == 2 && h[5] == 1
            && (h[16] & 0xff) == 3 && (h[18] & 0xff) == 0xB7 && h[19] == 0;
    }

    /** True when the manifest build is not the one already installed (or nothing is installed). */
    static boolean needsInstall(Entry e, String installedSha) { return installedSha == null || !installedSha.equals(e.sha256); }

    // ---- state: filesDir/cores/state.json = {"<name>":{"sha":..,"file":..,"systems":[..]}} , bad = sha list ----
    private static File dir(Context c) { File d = new File(c.getFilesDir(), "cores"); d.mkdirs(); return d; }
    private static JSONObject state(Context c) {
        try (InputStream in = new java.io.FileInputStream(new File(dir(c), "state.json"))) {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream(); byte[] x = new byte[4096]; int n; while ((n = in.read(x)) > 0) b.write(x, 0, n);
            return new JSONObject(b.toString("UTF-8"));
        } catch (Exception e) { return new JSONObject(); }
    }
    private static void save(Context c, JSONObject s) {
        try { File t = new File(dir(c), "state.tmp"); try (FileOutputStream o = new FileOutputStream(t)) { o.write(s.toString().getBytes("UTF-8")); } t.renameTo(new File(dir(c), "state.json")); } catch (Exception ignored) { }
    }
    private static boolean isBad(JSONObject s, String sha) { JSONArray b = s.optJSONArray("bad"); if (b != null) for (int i = 0; i < b.length(); i++) if (sha.equals(b.optString(i))) return true; return false; }

    /** The file the player should load: a good downloaded build if there is one, else the bundled core, else null. */
    /** Pure choice: a good downloaded core wins, then the bundled one, else null (core missing: the caller must tell the user, never fail silently). */
    static String choose(String downloaded, boolean downloadedOk, String bundledPath, boolean bundledExists) {
        if (downloaded != null && downloadedOk) return downloaded;
        return bundledExists ? bundledPath : null;
    }

    static boolean preferPackaged(String core, boolean exists) { return "play".equals(core) && exists; }

    static String pick(Context c, String core) {
        // This APK carries the pinned Play telemetry build. Do not let an older
        // on-demand copy silently hide the bundled fix on an in-place update.
        String packaged = c.getApplicationInfo().nativeLibraryDir + "/lib" + core + "_libretro_android.so";
        if (preferPackaged(core, new File(packaged).isFile())) return packaged;
        try {
            JSONObject s = state(c), e = s.optJSONObject(core);
            if (e != null && !BuildConfigPlay.on()) {
                File f = new File(dir(c), e.optString("file", "x"));
                if (f.isFile() && !isBad(s, e.optString("sha")) && f.length() > 0) return f.getAbsolutePath();
            }
        } catch (Exception ignored) { }
        File b = new File(c.getApplicationInfo().nativeLibraryDir, "lib" + core + "_libretro_android.so");
        return b.exists() ? b.getAbsolutePath() : null;
    }

    static boolean isDownloaded(Context c, String path) { return path != null && path.startsWith(dir(c).getAbsolutePath()); }

    /** The player calls this when a downloaded core did not finish a run cleanly: it is skipped from now on (the bundled one is used) until a different build arrives. */
    static void markBad(Context c, String path) {
        try {
            JSONObject s = state(c); java.util.Iterator<String> it = s.keys();
            while (it.hasNext()) { String k = it.next(); if ("bad".equals(k)) continue; JSONObject e = s.optJSONObject(k); if (e != null && path.endsWith(e.optString("file", "\u0000"))) { JSONArray b = s.optJSONArray("bad"); if (b == null) b = new JSONArray(); b.put(e.optString("sha")); s.put("bad", b); } }
            save(c, s);
        } catch (Exception ignored) { }
    }

    /** system id -> core name for downloaded cores that declare systems the bundled table does not know. */
    static Map<String, String> extraSystems(Context c) {
        Map<String, String> m = new HashMap<>();
        try {
            JSONObject s = state(c); java.util.Iterator<String> it = s.keys();
            while (it.hasNext()) { String k = it.next(); JSONObject e = s.optJSONObject(k); if (e == null || "bad".equals(k)) continue; JSONArray a = e.optJSONArray("systems"); if (a != null) for (int i = 0; i < a.length(); i++) m.put(a.optString(i), k); }
        } catch (Exception ignored) { }
        return m;
    }

    static String sha256(File f) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new java.io.FileInputStream(f)) { byte[] b = new byte[65536]; int n; while ((n = in.read(b)) > 0) d.update(b, 0, n); }
        StringBuilder sb = new StringBuilder(); for (byte x : d.digest()) sb.append(String.format("%02x", x)); return sb.toString();
    }

    /** Downloads, verifies and installs one core. Returns "ok", "same" (already installed) or a short error code. Never throws. */
    /** Byte progress of one core's download. The core name travels with it so several installs can share one sink. */
    interface Progress { void on(String core, long done, long total); }

    /** Progress plus the final verdict of a core during a full sync, so the UI can close the row it opened. */
    interface SyncSink extends Progress { void done(String core, boolean ok, String code); }

    static String install(Context c, Entry e) { return install(c, e, null); }

    private static final Object INSTALL_LOCK = new Object();

    /** One core at a time. Two callers (the update check in Bridge and the background job) both sync the whole list, and a shared .part file made one attempt delete the other's temp file. */
    static String install(Context c, Entry e, Progress pr) {
        if (BuildConfigPlay.on()) return "play";
        synchronized (INSTALL_LOCK) {
            String r = "error";
            // A slow mobile line is the normal case, not an error: each retry resumes from the bytes already on disk,
            // so extra attempts cost nothing already paid for.
            final int total = CoreRetry.attempts();
            for (int attempt = 0; attempt < total; attempt++) {
                // Only the last attempt prints the exception: a DNS blip that the next attempt fixes must not read
                // as a failure in the log or in the diagnostics feed.
                r = installOnce(c, e, pr, CoreRetry.logDetail(attempt));
                if (attempt > 0 || !r.equals("ok")) ZgLog.w("cores", "install " + e.name + " attempt " + (attempt + 1) + "/" + total + " -> " + r);
                if (!CoreRetry.retryable(r)) return r;
                if (attempt < total - 1) {
                    try { Thread.sleep(CoreRetry.waitMs(attempt + 1)); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); break; }
                }
            }
            ZgLog.w("cores", "install " + e.name + " gave up after retries -> " + r);
            return r;
        }
    }

    static boolean isRetryable(String r) { return CoreRetry.retryable(r); }

    /** Bytes a Range request may keep: only a plausible prefix of the file, never a complete or oversized part. */
    static long resumeFrom(long partLen, long total) { return partLen > 0 && total > 0 && partLen < total ? partLen : 0; }

    private static String freeMb(Context c) { try { android.os.StatFs f = new android.os.StatFs(c.getFilesDir().getAbsolutePath()); return String.valueOf(f.getAvailableBytes() / (1024 * 1024)); } catch (Throwable t) { return "?"; } }

    /** The APK's own copy of a core (lib/<abi>/lib<name>_libretro_android.so), or null when this APK does not bundle it. */
    private static File bundledFile(Context c, String name) {
        try {
            File f = new File(c.getApplicationInfo().nativeLibraryDir, "lib" + name + "_libretro_android.so");
            return f.isFile() ? f : null;
        } catch (Throwable t) { return null; }
    }

    /** Pure rule: the APK already carries exactly the build the manifest offers, so there is nothing to download. */
    static boolean bundledMatches(String bundledSha, String manifestSha) {
        return bundledSha != null && manifestSha != null && !bundledSha.isEmpty() && !manifestSha.isEmpty() && bundledSha.equalsIgnoreCase(manifestSha);
    }

    /**
     * sha256 of the APK's copy, hashed once per app version and cached in state under "bundled" so later syncs never re-hash it.
     * A new APK (different versionCode) drops the cache, because its bundled bytes are new.
     */
    private static String bundledSha(Context c, JSONObject s, String name, File f) {
        int code = 0;
        try { code = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode; } catch (Throwable ignored) { }
        JSONObject map = s.optJSONObject("bundled");
        try {
            if (map == null || s.optInt("bundled_v", -1) != code) { map = new JSONObject(); s.put("bundled", map); s.put("bundled_v", code); }
        } catch (Throwable t) { return null; }
        String got = map.optString(name, "");
        if (!got.isEmpty()) return got;
        try {
            String sha = sha256(f);
            map.put(name, sha);
            save(c, s);
            return sha;
        } catch (Throwable t) { ZgLog.w("cores", "bundled hash failed " + name + ": " + t.getClass().getSimpleName()); return null; }
    }

    private static String installOnce(Context c, Entry e, Progress pr, boolean logDetail) {
        File tmp = null;
        try {
            JSONObject s = state(c), cur = s.optJSONObject(e.name);
            if (cur != null && e.sha256.equals(cur.optString("sha"))) {
                if (cur.optBoolean("bundled", false) && bundledFile(c, e.name) != null) return "same";
                if (new File(dir(c), cur.optString("file", "x")).isFile()) return "same";
            }
            // A fresh install must not download a core the APK already carries: hash the bundled copy once and skip it.
            File bundled = bundledFile(c, e.name);
            if (bundled != null) {
                String bs = bundledSha(c, s, e.name, bundled);
                if (bundledMatches(bs, e.sha256)) {
                    s.put(e.name, new JSONObject().put("sha", e.sha256).put("file", bundled.getName()).put("bundled", true).put("systems", new JSONArray(e.systems)));
                    save(c, s);
                    ZgLog.w("cores", "bundled copy already matches, no download: " + e.name + " " + e.sha256.substring(0, 12));
                    return "same";
                }
            }
            File d = dir(c);
            if (!d.isDirectory()) { try { d.delete(); } catch (Exception ig) { } d.mkdirs(); ZgLog.w("cores", "install " + e.name + " cores dir was not a directory, recreated isdir=" + d.isDirectory() + " free_mb=" + freeMb(c)); }
            // The partial file is named after the build's sha, so it survives a broken connection and a later retry
            // continues from the same bytes; a different build can never be resumed onto.
            String fn = "lib" + e.name + "_" + e.sha256.substring(0, 12) + ".so";
            tmp = new File(d, "lib" + e.name + "_" + e.sha256.substring(0, 12) + ".part");
            sweepParts(d, tmp.getName());
            long have = resumeFrom(tmp.isFile() ? tmp.length() : 0, e.size);
            if (have != (tmp.isFile() ? tmp.length() : 0)) { try { tmp.delete(); } catch (Exception ig) { } }
            if (have > 0 && pr != null) pr.on(e.name, have, e.size);   // a resumed download shows its real starting point
            if (have < e.size) {
                if (pr != null && have == 0) pr.on(e.name, 0, e.size);   // the row appears at once, so a slow line never looks stuck
                String tr = transfer(e, tmp, have, pr);
                if (!tr.equals("ok")) return tr;
            }
            long tot = tmp.length();
            if (tot != e.size) { ZgLog.w("cores", "install " + e.name + " size got=" + tot + " want=" + e.size); return "size"; }
            byte[] head = new byte[20];
            try (InputStream in = new java.io.FileInputStream(tmp)) { if (in.read(head) < 20) { tmp.delete(); return "elf"; } }
            if (!isArm64Elf(head)) { tmp.delete(); return "elf"; }
            if (!e.sha256.equals(sha256(tmp))) { tmp.delete(); return "sha"; }   // corrupt bytes are never resumed onto
            File dest = new File(dir(c), fn);
            if (dest.isFile()) dest.delete();
            if (!tmp.renameTo(dest)) return "move";
            dest.setReadOnly();   // Android 14+ refuses to load a writable native library
            tmp = null;
            JSONObject ne = new JSONObject().put("sha", e.sha256).put("file", fn).put("systems", new JSONArray(e.systems));
            String old = cur == null ? null : cur.optString("file", null);
            s.put(e.name, ne); save(c, s);
            if (old != null && !old.equals(fn)) new File(dir(c), old).delete();
            return "ok";
        } catch (java.net.SocketTimeoutException te) {
            long have = tmp != null && tmp.isFile() ? tmp.length() : 0;
            if (logDetail) ZgLog.w("cores", "install " + e.name + " timeout after " + (te.getMessage() == null ? "?" : te.getMessage()) + " have_bytes=" + have + " want=" + e.size);
            return "timeout";
        } catch (java.io.FileNotFoundException fe) {
            File d2 = dir(c);
            if (logDetail) ZgLog.w("cores", "install " + e.name + " nofile isdir=" + d2.isDirectory() + " canwrite=" + d2.canWrite() + " free_mb=" + freeMb(c) + " tmp=" + (tmp == null ? "null" : tmp.getName()) + " msg=" + fe.getMessage());
            return "nofile";
        } catch (Exception ex) {
            // A retryable failure on a non-final attempt stays quiet: the attempt line above already says "error",
            // and a second line naming the exception would make a fixed-by-retry blip look like a real failure.
            if (logDetail) { String m = String.valueOf(ex.getMessage()); if (m.length() > 120) m = m.substring(0, 120); ZgLog.w("cores", "install " + e.name + " exc " + ex.getClass().getName() + ": " + m.replaceAll("[?&]sig=[^&\\s]*|jwt=[^&\\s]*", "")); }
            return "error";
        }
        finally { if (tmp != null) tmp.delete(); }
    }

    /**
     * One HTTP attempt for one core, continuing from the bytes already in `part` with a Range request.
     * A core is up to 80 MB on a mobile line, so this waits far longer per read than a JSON call (8 s) does.
     * Returns "ok" when the file is complete, "size" when the part or the server disagreed, or an error code.
     */
    private static String transfer(Entry e, File part, long have, Progress pr) throws Exception {
        java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(e.url).openConnection();
        try {
            h.setConnectTimeout(15000);
            h.setReadTimeout(90000);   // a stalled read on a mobile line is normal; 45 s gave up on a core mid-download
            h.setInstanceFollowRedirects(true);
            h.setUseCaches(false);
            h.setRequestProperty("Accept-Encoding", "identity");
            if (have > 0) h.setRequestProperty("Range", "bytes=" + have + "-");
            int code = h.getResponseCode();
            boolean append;
            if (code == 206 && have > 0) append = true;
            else if (code == 200) append = false;              // server ignored the Range: start clean rather than splice
            else if (code == 416) { try { part.delete(); } catch (Exception ig) { } return "size"; }
            else return "http";
            if (!allowedHost(h.getURL().getHost())) return "host";
            long tot = append ? have : 0;
            if (append) ZgLog.w("cores", "resuming " + e.name + " at " + have + "/" + e.size);
            else if (have > 0) ZgLog.w("cores", "resume refused for " + e.name + ", restarting from 0");
            try (InputStream in = h.getInputStream(); FileOutputStream o = new FileOutputStream(part, append)) {
                byte[] b = new byte[65536]; int n;
                while ((n = in.read(b)) > 0) {
                    tot += n;
                    if (tot > e.size || tot > MAX_SIZE) { try { part.delete(); } catch (Exception ig) { } return "size"; }
                    o.write(b, 0, n);
                    if (pr != null) pr.on(e.name, tot, e.size);
                }
            }
            return "ok";
        } finally { try { h.disconnect(); } catch (Exception ig) { } }
    }

    /** Only the project's own GitHub hosts may serve a core. */
    static boolean allowedHost(String host) { return host != null && (host.equals("github.com") || host.endsWith(".githubusercontent.com")); }

    /** Partial files for a different build (or the pre-resume naming) can never be continued: drop them. */
    private static void sweepParts(File d, String keep) {
        File[] fs = d.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            String n = f.getName();
            if (n.equals(keep) || !(n.endsWith(".part") || n.contains(".part."))) continue;
            try { if (f.delete()) ZgLog.w("cores", "removed stale partial " + n); } catch (Exception ig) { }
        }
    }

    /** Fetches cores.json from the fixed cores release (silent on any failure) and installs what is missing or outdated. */
    /** cores.json text from the fixed release, or null (offline, not published, too big). Never throws. */
    static String fetchRemote() {
        try {
            java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(CORES_URL).openConnection();
            h.setConnectTimeout(8000); h.setReadTimeout(8000); h.setInstanceFollowRedirects(true); h.setUseCaches(false);
            if (h.getResponseCode() != 200) return null;
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            try (InputStream in = h.getInputStream()) { byte[] b = new byte[4096]; int n, tot = 0; while ((n = in.read(b)) > 0) { tot += n; if (tot > 200_000) return null; bo.write(b, 0, n); } }
            return bo.toString("UTF-8");
        } catch (Exception e) { return null; }
    }

    static String syncRemote(Context c) { return syncRemote(c, null); }

    static String syncRemote(Context c, SyncSink sink) {
        if (BuildConfigPlay.on()) return "play";
        String j = fetchRemote();
        return j == null ? "offline" : syncFromManifest(c, j, sink);
    }

    /**
     * One-time cleanup. Older builds downloaded the play core even though the bundled one always wins in pick(),
     * so that copy just sat in filesDir/cores. Delete exactly that one file and drop its state entry; nothing else
     * in the cores folder is touched. Safe to call on every launch: it does nothing once the entry is gone.
     */
    static void dropCachedPlayCore(Context c) {
        if (BuildConfigPlay.on()) return;
        try {
            JSONObject s = state(c);
            JSONObject e = s.optJSONObject("play");
            if (e == null) return;
            String fn = e.optString("file", "");
            long bytes = 0;
            if (fn.matches("libplay_[a-z0-9_]*\\.so")) {
                File f = new File(dir(c), fn);
                if (f.isFile()) { bytes = f.length(); if (!f.delete()) { ZgLog.w("cores", "cached play core not deleted file=" + fn); return; } }
            }
            s.remove("play"); save(c, s);
            ZgLog.w("cores", "removed cached play core file=" + fn + " bytes=" + bytes);
        } catch (Throwable t) { ZgLog.w("cores", "cached play cleanup failed: " + t.getClass().getSimpleName()); }
    }

    /** Short error code for the UI when a core the user asked for cannot be installed. */
    static String errorCode(String r) { return "http".equals(r) || "offline".equals(r) || "error".equals(r) ? "network" : "play".equals(r) ? "core_play" : "nofile".equals(r) || "move".equals(r) ? "core_space" : "core_bad"; }

    /** Reads the cores list and installs what is missing or outdated. Needed = builds listed in the manifest that differ from what is installed. */
    static String syncFromManifest(Context c, String manifestJson) { return syncFromManifest(c, manifestJson, null); }

    static String syncFromManifest(Context c, String manifestJson, SyncSink sink) {
        if (BuildConfigPlay.on()) return "play";
        int ok = 0, fail = 0;
        for (Entry e : parse(manifestJson)) {
            if (e.name.equals("rpcs3") && pick(c, "rpcs3") == null) continue;   // heavy PS3 core: downloaded only when the user opens a PS3 game
            String r = install(c, e, sink);
            if (r.equals("ok")) ok++; else if (!r.equals("same")) { fail++; ZgLog.w("cores", "install " + e.name + " -> " + r); }
            if (sink != null && !r.equals("same")) sink.done(e.name, r.equals("ok"), r.equals("ok") ? null : errorCode(r));
        }
        return ok + "/" + fail;
    }
}
