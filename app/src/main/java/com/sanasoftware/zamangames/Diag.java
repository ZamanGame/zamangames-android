package com.sanasoftware.zamangames;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Diagnostics: technical data only (version, device model, GPU, core, game FILE NAME, speed, crash stack, log tail).
 * Nothing personal, no account, no paths. Off unless the user agreed (test builds default on). Reports wait in a small queue
 * on the device and are sent when there is a connection; failures are silent. Schema version 1.
 */
final class Diag {
    static final int SCHEMA = 1;
    /** Set when the Worker exists. Empty means: collect and queue only, never send. */
    static final String ENDPOINT = "https://zamangames-diagnostics.zamangames-eg.workers.dev/v1/report";
    private static final int MAX_QUEUE = 20, MAX_BYTES = 256 * 1024;
    private Diag() { }

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("zg_diag", Context.MODE_PRIVATE); }

    /**
     * A sideloaded (non-Play) build. Was "versionName contains alpha" until the -alpha suffix was dropped in 1.0.0;
     * the channel, not the name, decides: every build we publish ourselves is a sideload build, Play builds are not.
     */
    static boolean isTestBuild() { return !BuildConfig.PLAY; }

    /** "yes", "no" or "" (not asked yet). */
    static String choice(Context c) { return sp(c).getString("choice", ""); }

    static boolean enabled(Context c) {
        String ch = choice(c);
        return ch.isEmpty() ? isTestBuild() : ch.equals("yes");
    }

    static void setChoice(Context c, boolean on) { sp(c).edit().putString("choice", on ? "yes" : "no").apply(); if (!on) clearQueue(c); }

    static String installId(Context c) {
        SharedPreferences p = sp(c); String id = p.getString("install", "");
        if (id.isEmpty()) { id = UUID.randomUUID().toString(); p.edit().putString("install", id).apply(); }
        return id;
    }

    private static File dir(Context c) { File d = new File(c.getFilesDir(), "diag-queue"); d.mkdirs(); return d; }
    private static void clearQueue(Context c) { File[] f = dir(c).listFiles(); if (f != null) for (File x : f) x.delete(); }

    /** Remember what the player started, so a crash report after the fact can name core, game file and GPU. */
    static void noteGame(Context c, String core, String system, String gameFile) {
        String g = gameFile == null ? "" : gameFile; int i = Math.max(g.lastIndexOf('/'), g.lastIndexOf(':')); if (i >= 0) g = g.substring(i + 1);
        sp(c).edit().putString("core", core).putString("system", system).putString("game", g).putLong("startedAt", System.currentTimeMillis()).apply();
    }

    static void noteGpu(Context c, String renderer, String gl) { sp(c).edit().putString("gpu", renderer).putString("gl", gl).apply(); }

    /** Removes anything path-like or mail-like from log text. */
    static String scrub(String s) {
        if (s == null) return "";
        s = s.replaceAll("/(storage|data|sdcard|mnt)/[^\\s,;)\"']*/", "<path>/");
        s = s.replaceAll("content://[^\\s,;)\"']*", "<uri>");
        s = s.replaceAll("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}", "<mail>");
        return s;
    }

    private static long ramMb(Context c) {
        try { android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo(); ((android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(mi); return mi.totalMem / 1048576L; } catch (Throwable t) { return 0; }
    }

    private static JSONObject base(Context c, String type) throws Exception {
        JSONObject o = new JSONObject();
        SharedPreferences p = sp(c);
        o.put("schema", SCHEMA).put("type", type).put("session_id", UUID.randomUUID().toString().replace("-", "")).put("version", BuildConfig.VERSION_NAME).put("install", installId(c)).put("at", System.currentTimeMillis());
        o.put("app", BuildConfig.VERSION_NAME).put("vc", BuildConfig.VERSION_CODE);
        o.put("android", android.os.Build.VERSION.RELEASE).put("api", android.os.Build.VERSION.SDK_INT);
        o.put("model", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL).put("soc", android.os.Build.HARDWARE).put("abi", android.os.Build.SUPPORTED_ABIS[0]);
        try { o.put("ram_mb", ramMb(c)).put("cpus", Runtime.getRuntime().availableProcessors()); } catch (Throwable ignored) { }
        o.put("gpu", p.getString("gpu", "")).put("gl", p.getString("gl", "")).put("core", p.getString("core", "")).put("system", p.getString("system", "")).put("game", p.getString("game", "")).put("game_file", p.getString("game", ""));
        return o;
    }

    private static void put(Context c, JSONObject o) {
        try {
            String s = o.toString();
            while (s.length() > MAX_BYTES && o.has("log_tail")) { String l = o.getString("log_tail"); o.put("log_tail", l.substring(l.length() / 2)); s = o.toString(); }
            File d = dir(c); File[] f = d.listFiles();
            if (f != null && f.length >= MAX_QUEUE) { java.util.Arrays.sort(f); f[0].delete(); }
            File t = new File(d, System.currentTimeMillis() + "-" + o.optString("type") + ".json");
            java.nio.file.Files.write(t.toPath(), s.getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) { }
    }

    /** Called at app start after the last exits and native crashes were read. abnormal = a crash, ANR or native crash was found. */
    static void onLaunch(Context c, boolean abnormal, String lastExitLines) {
        try {
            if (!enabled(c)) return;
            if (abnormal) {
                JSONObject o = base(c, lastExitLines.contains("ANR") ? "anr" : "crash");
                o.put("crash", scrub(lastExitLines));
                String all = ZgLog.readAll(c);
                o.put("log_tail", scrub(all.length() > 64_000 ? all.substring(all.length() - 64_000) : all));
                put(c, o);
            }
            flush(c);
        } catch (Throwable ignored) { }
    }

    /** One summary per game session. Always sent (denominator for crash rates); the log tail only when it looked broken. */
    static void session(Context c, boolean gotFrame, int[] fps, long seconds, int audioFill) {
        try {
            if (!enabled(c)) return;
            int n = fps == null ? 0 : fps.length;
            int[] s = fps == null ? new int[0] : fps.clone(); java.util.Arrays.sort(s);
            int med = n == 0 ? 0 : s[n / 2], p90 = n == 0 ? 0 : s[Math.min(n - 1, n * 9 / 10)], min = n == 0 ? 0 : s[0];
            boolean broken = !gotFrame || med < 20;
            JSONObject o = base(c, "play");
            long sum = 0; for (int v : s) sum += v;
            o.put("got_frame", gotFrame).put("fps_avg", n == 0 ? 0 : Math.round(sum / (float) n)).put("fps_min", min).put("fps_p1", min).put("fps_median", med).put("fps_p90", p90).put("samples", n).put("seconds", seconds).put("audio_fill", audioFill).put("broken", broken);
            { String all = ZgLog.readAll(c); String fp = frameFingerprints(all); if (broken || !fp.isEmpty()) { String tail = all.length() > 16_000 ? all.substring(all.length() - 16_000) : all; o.put("log_tail", (fp.isEmpty() ? "" : fp + "\n") + scrub(tail)); } }
            put(c, o);
            flush(c);
        } catch (Throwable ignored) { }
    }

    /** The frame fingerprint lines the core writes when a capture config is present. They can sit anywhere in the log, so they are pulled out whole instead of relying on the tail window. */
    private static String frameFingerprints(String log) {
        if (log == null || log.isEmpty()) return "";
        StringBuilder b = new StringBuilder();
        for (String line : log.split("\n")) {
            if (!line.contains("framefp")) continue;
            b.append(line.trim()).append('\n');
            if (b.length() > 2000) break;
        }
        return b.toString().trim();
    }

    /** Download speed sample: host and sizes only, never the full link. */
    static void download(Context c, String kind, String host, long bytes, long ttfbMs, long totalMs, int hops) {
        try {
            float mbs = totalMs > 0 ? (bytes / 1048576f) / (totalMs / 1000f) : 0f;
            ZgLog.w("speed", kind + " host=" + host + " size=" + bytes / 1024 + "KB ttfb=" + ttfbMs + "ms total=" + totalMs + "ms rate=" + String.format(java.util.Locale.US, "%.2f", mbs) + "MB/s redirects=" + hops);
            if (!enabled(c) || bytes < 1_000_000) return;
            JSONObject o = base(c, "download");
            o.put("kind", kind).put("host", host).put("bytes", bytes).put("ttfb_ms", ttfbMs).put("total_ms", totalMs).put("secs", Math.round(totalMs / 100f) / 10.0).put("mb_s", Math.round(mbs * 100) / 100.0).put("mbps", Math.round(mbs * 8 * 100) / 100.0).put("redirects", hops);
            put(c, o); flush(c);
        } catch (Throwable ignored) { }
    }

    private static volatile boolean flushing;

    /** Sends queued reports (best effort, one thread, at most 20 per day). */
    static void flush(final Context c) {
        if (ENDPOINT.isEmpty() || flushing || !enabled(c)) return;
        flushing = true;
        final Context app = c.getApplicationContext();
        Thread t = new Thread(() -> {
            try {
                SharedPreferences p = sp(app);
                String day = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(new java.util.Date());
                int sent = p.getString("day", "").equals(day) ? p.getInt("sent", 0) : 0;
                File[] fl = dir(app).listFiles(); if (fl == null) return;
                java.util.Arrays.sort(fl);
                for (File f : fl) {
                    if (System.currentTimeMillis() - f.lastModified() > 7L * 86400_000L) { f.delete(); continue; }
                    if (sent >= 20) break;
                    byte[] body = java.nio.file.Files.readAllBytes(f.toPath());
                    HttpURLConnection h = (HttpURLConnection) new URL(ENDPOINT).openConnection();
                    h.setConnectTimeout(8000); h.setReadTimeout(10000); h.setRequestMethod("POST"); h.setDoOutput(true);
                    h.setRequestProperty("Content-Type", "application/json"); h.setRequestProperty("X-Zg-Schema", String.valueOf(SCHEMA));
                    try (OutputStream os = h.getOutputStream()) { os.write(body); }
                    int code = h.getResponseCode(); h.disconnect();
                    if (code >= 200 && code < 300) { f.delete(); sent++; p.edit().putString("day", day).putInt("sent", sent).apply(); }
                    else if (code >= 400 && code < 500) f.delete();   // refused for good: do not retry forever
                    else break;
                }
            } catch (Throwable ignored) { }
            finally { flushing = false; }
        }, "zg-diag");
        t.setDaemon(true); t.start();
    }
}
