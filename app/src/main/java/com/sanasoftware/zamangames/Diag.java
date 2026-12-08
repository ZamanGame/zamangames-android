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

    /**
     * One summary per game session. Always sent (denominator for crash rates). The pacing numbers ride along so a
     * slow session can be read without the log: the rolling window, and the warm-up (first 60 s) against the steady
     * state. The log tail is only attached when the session looked broken; the metric lines always are.
     */
    static void session(Context c, boolean gotFrame, int[] fps, long seconds, int audioFill, String timingStats, String timeline, String phaseTimeline) {
        try {
            if (!enabled(c)) return;
            put(c, sessionJson(c, gotFrame, fps, seconds, audioFill, timingStats, timeline, phaseTimeline));
            flush(c);
        } catch (Throwable ignored) { }
    }

    /** Queues and sends one report that a caller already built (the PS2 bench summary, once the user taps send). */
    static void sendNow(Context c, JSONObject o) {
        try { if (o == null) return; put(c, o); flush(c); } catch (Throwable ignored) { }
    }

    /** The session report itself, without queueing it, so the bench summary can show the same numbers it will send. */
    static JSONObject sessionJson(Context c, boolean gotFrame, int[] fps, long seconds, int audioFill, String timingStats, String timeline, String phaseTimeline) {
        try {
            if (!enabled(c)) return null;
            int n = fps == null ? 0 : fps.length;
            int[] s = fps == null ? new int[0] : fps.clone(); java.util.Arrays.sort(s);
            int med = percentile(s, 0.50), p90 = percentile(s, 0.90), min = n == 0 ? 0 : s[0];
            boolean broken = !gotFrame || med < 20;
            FrameStats fs = FrameStats.parse(timingStats, timeline);
            JSONObject o = base(c, "play");
            long sum = 0; for (int v : s) sum += v;
            o.put("got_frame", gotFrame).put("fps_avg", n == 0 ? 0 : Math.round(sum / (float) n)).put("fps_min", min)
                    .put("fps_p1", percentile(s, 0.01)).put("fps_p5", percentile(s, 0.05)).put("fps_median", med)
                    .put("fps_p90", p90).put("fps_p95", percentile(s, 0.95)).put("samples", n).put("seconds", seconds)
                    .put("audio_fill", audioFill).put("broken", broken);
            if (fs.n > 0 || fs.buckets > 0) {
                o.put("ftime_n", fs.n).put("ftime_p50_ms", ms(fs.p50Us)).put("ftime_p95_ms", ms(fs.p95Us))
                        .put("ftime_p99_ms", ms(fs.p99Us)).put("ftime_max_ms", ms(fs.maxUs)).put("jank_pct", fs.jankPct)
                        .put("warm_frames", fs.warmFrames).put("warm_over20_pct", FrameStats.pctOf(fs.warmFrames, fs.warmOver20)).put("warm_mean_ms", fs.warmMeanMs)
                        .put("steady_frames", fs.steadyFrames).put("steady_over20_pct", FrameStats.pctOf(fs.steadyFrames, fs.steadyOver20)).put("steady_mean_ms", fs.steadyMeanMs)
                        .put("jank_buckets", fs.jankBuckets).put("buckets", fs.buckets);
                if (!fs.timeline.isEmpty()) o.put("frame_timeline", fs.timeline);
            }
            if (phaseTimeline != null && !phaseTimeline.isEmpty()) o.put("phase_timeline", phaseTimeline.length() > 20000 ? phaseTimeline.substring(phaseTimeline.length() - 20000) : phaseTimeline);
            // 0.1% low: the worst one frame in a thousand, next to the 1% low above.
            o.put("fps_p0_1", percentile(s, 0.001));
            // Dropped frames: frames slower than 33 ms in the steady state (past the 60 s warm-up).
            { int dropped = 0; long droppedWarm = 0;
              java.util.regex.Matcher bm = java.util.regex.Pattern.compile("b(\\d+) n=(\\d+) o20=(\\d+) o33=(\\d+)").matcher(timeline == null ? "" : timeline);
              while (bm.find()) { int idx = Integer.parseInt(bm.group(1)); int over33 = Integer.parseInt(bm.group(4));
                  if (idx >= FrameStats.WARM_BUCKETS) dropped += over33; else droppedWarm += over33; }
              o.put("dropped_frames", dropped).put("dropped_frames_warm", droppedWarm); }
            { String all = ZgLog.readAll(c); String fp = frameFingerprints(all);
              StringBuilder t = new StringBuilder();
              if (broken || !fp.isEmpty()) { if (!fp.isEmpty()) t.append(fp).append('\n'); String tail = all.length() > 16_000 ? all.substring(all.length() - 16_000) : all; t.append(scrub(tail)); }
              String m = metricsTail(all); if (!m.isEmpty()) { if (t.length() > 0) t.append('\n'); t.append(m); }
              if (t.length() > 0) o.put("log_tail", t.toString()); }
            { String all0 = ZgLog.readAll(c);
              int gpuPct = -1, gpuDisj = -1;
              try {
                  java.util.regex.Matcher gm = java.util.regex.Pattern.compile("phase_v1b[^\n]*gpu_avg_us=(\\d+)[^\n]*gpu_disj=(\\d+)").matcher(all0);
                  String lastGpu = null;
                  while (gm.find()) lastGpu = gm.group(1) + "|" + gm.group(2);
                  java.util.regex.Matcher wm = java.util.regex.Pattern.compile("phase_v1 [^\n]*wall_us=(\\d+)[^\n]*flips=(\\d+)").matcher(all0);
                  String lastWin = null;
                  while (wm.find()) lastWin = wm.group(1) + "|" + wm.group(2);
                  if (lastGpu != null && lastWin != null) {
                      String[] g = lastGpu.split("\\|"); String[] w = lastWin.split("\\|");
                      long gpuAvg = Long.parseLong(g[0]); gpuDisj = Integer.parseInt(g[1]);
                      long wall = Long.parseLong(w[0]); long flips = Long.parseLong(w[1]);
                      if (wall > 0 && flips > 0 && gpuDisj == 0) gpuPct = (int) Math.min(100, Math.round(100.0 * gpuAvg * flips / wall));
                  }
              } catch (Throwable ignored) { }
              o.put("gpu_busy_pct", gpuPct).put("gpu_disjoint", gpuDisj)
               .put("bottleneck", gpuPct < 0 ? "unknown" : (gpuPct >= 80 ? "gpu" : (gpuPct <= 50 ? "cpu" : "mixed"))); }
            return o;
        } catch (Throwable ignored) { return null; }
    }

    private static double ms(int us) { return Math.round(us / 100.0) / 10.0; }

    /** Nearest-rank percentile of an already sorted array; 0 when there is nothing to read. */
    static int percentile(int[] sorted, double p) {
        if (sorted == null || sorted.length == 0) return 0;
        int i = (int) Math.round(p * (sorted.length - 1));
        return sorted[Math.max(0, Math.min(sorted.length - 1, i))];
    }

    /**
     * The last line of each metric the player writes (speed, phase, threads, device, audio, frametime), in the order
     * they were written. Small and always useful: it says which part was loaded (core, renderer, audio, UI) even when
     * nothing crashed, so a slow session does not need a crash report to be read.
     */
    private static String metricsTail(String log) {
        if (log == null || log.isEmpty()) return "";
        String[] tags = {"speed ", "phase ", "frametime ", "threads ", "device ", "audio ", "quality "};
        String[] last = new String[tags.length];
        for (String line : log.split("\n")) {
            for (int i = 0; i < tags.length; i++) if (line.contains(tags[i])) { last[i] = line.trim(); break; }
        }
        StringBuilder b = new StringBuilder();
        for (String l : last) {
            if (l == null) continue;
            if (b.length() + l.length() > 4000) break;
            if (b.length() > 0) b.append('\n');
            b.append(l);
        }
        return scrub(b.toString());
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
