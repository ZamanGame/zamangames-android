package com.sanasoftware.zamangames;

import android.content.Context;
import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Small on-device log kept in a private file (max ~100 KB). Read by the "copy error log" button. Never sent anywhere. */
final class ZgLog {
    private static File file;
    private static final long MAX = 1_500_000;
    private ZgLog() { }

    static synchronized void init(Context c) {
        if (file != null) return;
        long t0 = android.os.SystemClock.uptimeMillis();
        file = new File(c.getFilesDir(), "zg-log.txt");
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> { w("CRASH", "thread " + t.getName(), e); if (prev != null) prev.uncaughtException(t, e); });
        capture = new StringBuilder();
        // Each phase is timed and written as one line, so a slow start names the phase that cost the time instead of
        // leaving us to guess. to_init_ms is measured from the system's own process start, not from here.
        long a = android.os.SystemClock.uptimeMillis();
        logLastExits(c);
        long b = android.os.SystemClock.uptimeMillis();
        ingestNativeCrash(c);
        long d = android.os.SystemClock.uptimeMillis();
        ingestCrumbs(c);
        long e = android.os.SystemClock.uptimeMillis();
        String cap = capture.toString(); capture = null;
        w("startup", "exit_reasons_ms=" + (b - a) + " native_ms=" + (d - b) + " crumbs_ms=" + (e - d) + " to_init_ms=" + (t0 - processStartUptime()));
        try { Diag.onLaunch(c, cap.length() > 0, cap); } catch (Throwable ignored) { }
        w("startup", "launch_report_ms=" + (android.os.SystemClock.uptimeMillis() - e));
    }

    /** The system's uptime when this process started, so a start-to-log number is real and not just this method. */
    private static long processStartUptime() {
        try { if (android.os.Build.VERSION.SDK_INT >= 24) return android.os.Process.getStartUptimeMillis(); } catch (Throwable ignored) { }
        return android.os.SystemClock.uptimeMillis();
    }

    private static StringBuilder capture;

    /** Moves what the native crash recorder wrote (see PlayFix.recordCrashes) into the log, line by line, then removes the file. */
    private static void ingestNativeCrash(Context c) {
        try {
            File f = new File(c.getFilesDir(), "native-crash.txt");
            if (!f.isFile()) return;
            try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(f))) {
                String l; int n = 0;
                w("NATIVE", "crash recorded by the native handler:");
                while ((l = r.readLine()) != null && n++ < 120) { if (!l.trim().isEmpty()) w("NATIVE", l.length() > 220 ? l.substring(0, 220) : l); }
            }
            f.delete();
        } catch (Throwable t) { w("NATIVE", "read failed: " + t.getClass().getSimpleName()); }
    }

    /** The destroy-path breadcrumbs of the last player session (file written by the native destroy code): log the last 40 lines, then remove the file. */
    private static void ingestCrumbs(Context c) {
        try {
            File f = new File(c.getFilesDir(), "zg-crumbs.txt");
            if (!f.isFile()) return;
            java.util.ArrayList<String> ls = new java.util.ArrayList<>();
            try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(f))) { String l; while ((l = r.readLine()) != null) if (!l.trim().isEmpty()) ls.add(l.length() > 120 ? l.substring(0, 120) : l); }
            w("CRUMB", "close path of the last player session, " + ls.size() + " lines, last one is the last step reached:");
            for (int i = Math.max(0, ls.size() - 40); i < ls.size(); i++) w("CRUMB", ls.get(i));
            f.delete();
        } catch (Throwable t) { w("CRUMB", "read failed: " + t.getClass().getSimpleName()); }
    }

    /** Native crashes (SIGSEGV inside a core) never reach the Java handler; Android 11+ remembers how each process ended, so record that. */
    private static void logLastExits(Context c) {
        if (android.os.Build.VERSION.SDK_INT < 30) return;
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            java.util.List<android.app.ApplicationExitInfo> l = am.getHistoricalProcessExitReasons(c.getPackageName(), 0, 6);
            android.content.SharedPreferences sp = c.getSharedPreferences("zg_exit", Context.MODE_PRIVATE);
            long seen = sp.getLong("seen", 0), max = seen;
            for (android.app.ApplicationExitInfo x : l) {
                if (x.getTimestamp() <= seen) continue;
                max = Math.max(max, x.getTimestamp());
                int r = x.getReason();
                if (r == android.app.ApplicationExitInfo.REASON_EXIT_SELF || r == android.app.ApplicationExitInfo.REASON_USER_REQUESTED) continue;
                String name = r == android.app.ApplicationExitInfo.REASON_CRASH_NATIVE ? "CRASH_NATIVE" : r == android.app.ApplicationExitInfo.REASON_CRASH ? "CRASH" : r == android.app.ApplicationExitInfo.REASON_LOW_MEMORY ? "LOW_MEMORY" : r == android.app.ApplicationExitInfo.REASON_ANR ? "ANR" : r == android.app.ApplicationExitInfo.REASON_SIGNALED ? "SIGNALED" : r == android.app.ApplicationExitInfo.REASON_INITIALIZATION_FAILURE ? "INIT_FAIL" : "reason" + r;
                w("EXIT", x.getProcessName() + " ended: " + name + " status=" + x.getStatus() + " importance=" + x.getImportance() + " desc=" + x.getDescription() + " at " + new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date(x.getTimestamp())));
                if (r == android.app.ApplicationExitInfo.REASON_CRASH_NATIVE) { logTombstone(x); logLogcat(); }
            }
            sp.edit().putLong("seen", max).apply();
        } catch (Throwable ignored) { }
    }

    /** The native crash report Android keeps (protobuf): pull out the readable text (signal, abort message, library and function names in the stack). */
    private static void logTombstone(android.app.ApplicationExitInfo x) {
        try (java.io.InputStream in = x.getTraceInputStream()) {
            if (in == null) { w("EXIT", "no tombstone trace available"); return; }
            byte[] b = new byte[200_000]; int n = 0, k;
            while (n < b.length && (k = in.read(b, n, b.length - n)) > 0) n += k;
            java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
            StringBuilder cur = new StringBuilder();
            for (int i = 0; i <= n; i++) {
                int ch = i < n ? (b[i] & 0xff) : 0;
                if (ch >= 32 && ch < 127) cur.append((char) ch);
                else { if (cur.length() >= 5) out.add(cur.toString()); cur.setLength(0); }
            }
            int c = 0;
            for (String t : out) {
                if (t.startsWith("/system/") || t.startsWith("/apex/") || t.startsWith("/vendor/")) continue;
                w("TOMB", t.length() > 160 ? t.substring(0, 160) : t);
                if (++c >= 40) break;
            }
        } catch (Throwable t) { w("EXIT", "tombstone read failed: " + t.getClass().getSimpleName()); }
    }

    /** Our own process logs survive the crash in the system log buffer and are readable by us: keep the lines that mention the core or the crash. */
    private static void logLogcat() {
        try {
            Process p = new ProcessBuilder("logcat", "-d", "-v", "brief", "-t", "600").redirectErrorStream(true).start();
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()));
            String l; int c = 0;
            java.util.ArrayDeque<String> keep = new java.util.ArrayDeque<>();
            while ((l = r.readLine()) != null) {
                String lo = l.toLowerCase(Locale.US);
                if (lo.contains("libplay") || lo.contains("play!") || lo.contains("libretro") || lo.contains("fatal signal") || lo.contains("sigsegv") || lo.contains("abort message") || lo.contains("egl") || lo.contains("opengl") || lo.contains("glretro")) {
                    keep.add(l.length() > 200 ? l.substring(0, 200) : l);
                    if (keep.size() > 30) keep.removeFirst();
                }
            }
            for (String s : keep) w("LOGCAT", s);
            p.destroy();
        } catch (Throwable t) { w("EXIT", "logcat read failed: " + t.getClass().getSimpleName()); }
    }

    static synchronized void w(String tag, String msg, Throwable e) {
        if (file == null) return;
        if (capture != null && (tag.equals("EXIT") || tag.equals("NATIVE") || tag.equals("TOMB")) && capture.length() < 20000) capture.append(tag).append(' ').append(msg).append('\n');
        try {
            if (file.length() > MAX) { File old = new File(file.getPath() + ".old"); old.delete(); file.renameTo(old); }
            try (PrintWriter p = new PrintWriter(new FileWriter(file, true))) {
                p.println(new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date()) + " " + tag + " " + msg);
                if (e != null) { StringWriter sw = new StringWriter(); e.printStackTrace(new PrintWriter(sw)); String s = sw.toString(); p.println(s.length() > 1500 ? s.substring(0, 1500) : s); }
            }
        } catch (Exception ignored) { }
    }

    static void w(String tag, String msg) { w(tag, msg, null); }

    /** The whole kept log (previous part, then current), oldest first. Used by the "send log" file. */
    static synchronized String readAll(Context c) {
        try {
            StringBuilder sb = new StringBuilder();
            File o = new File(c.getFilesDir(), "zg-log.txt.old");
            if (o.exists()) sb.append(new String(java.nio.file.Files.readAllBytes(o.toPath()), StandardCharsets.UTF_8));
            File f = new File(c.getFilesDir(), "zg-log.txt");
            if (f.exists()) sb.append(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            return sb.length() == 0 ? "(السجل فاضي)" : sb.toString();
        } catch (Exception e) { return "(مقدرتش أقرا السجل)"; }
    }

    static synchronized String read(Context c) {
        try {
            File f = new File(c.getFilesDir(), "zg-log.txt");
            if (!f.exists()) return "(السجل فاضي)";
            String s = new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            return s.length() > 6000 ? s.substring(s.length() - 6000) : s;
        } catch (Exception e) { return "(مقدرتش أقرا السجل)"; }
    }
}
