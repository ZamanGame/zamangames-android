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
    private static final long MAX = 100_000;
    private ZgLog() { }

    static synchronized void init(Context c) {
        if (file != null) return;
        file = new File(c.getFilesDir(), "zg-log.txt");
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> { w("CRASH", "thread " + t.getName(), e); if (prev != null) prev.uncaughtException(t, e); });
    }

    static synchronized void w(String tag, String msg, Throwable e) {
        if (file == null) return;
        try {
            if (file.length() > MAX) file.delete();
            try (PrintWriter p = new PrintWriter(new FileWriter(file, true))) {
                p.println(new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date()) + " " + tag + " " + msg);
                if (e != null) { StringWriter sw = new StringWriter(); e.printStackTrace(new PrintWriter(sw)); String s = sw.toString(); p.println(s.length() > 1500 ? s.substring(0, 1500) : s); }
            }
        } catch (Exception ignored) { }
    }

    static void w(String tag, String msg) { w(tag, msg, null); }

    static synchronized String read(Context c) {
        try {
            File f = new File(c.getFilesDir(), "zg-log.txt");
            if (!f.exists()) return "(السجل فاضي)";
            String s = new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            return s.length() > 6000 ? s.substring(s.length() - 6000) : s;
        } catch (Exception e) { return "(مقدرتش أقرا السجل)"; }
    }
}
