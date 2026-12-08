package com.sanasoftware.zamangames;

/**
 * Watches the main thread: a no-op posted every second measures how late it runs, so a stall long enough to become an
 * ANR shows up in the diagnostics feed as "mainthread stall_ms=..." instead of being guessed at.
 *
 * When a stall lasts more than 1.5 s, a second thread also records the main thread's stack at that moment, so the
 * report names the call that blocked it instead of leaving us to guess. One stack per stall, and nothing at all
 * while the main thread is healthy.
 */
public class ZgApp extends android.app.Application {
    /** uptime of the last main-thread tick, written by the main thread and read by the watcher. */
    private static volatile long beat = 0L;

    @Override public void onCreate() {
        super.onCreate();
        try {
            final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            final long[] last = {android.os.SystemClock.uptimeMillis()};
            Runnable tick = new Runnable() {
                @Override public void run() {
                    long now = android.os.SystemClock.uptimeMillis();
                    long late = now - last[0] - 1000L;
                    beat = now;
                    if (late > 1500L) {
                        try { ZgLog.w("mainthread", "stall_ms=" + late); } catch (Throwable ignored) { }
                    }
                    last[0] = now;
                    h.postDelayed(this, 1000L);
                }
            };
            h.postDelayed(tick, 1000L);
            startWatcher();
        } catch (Throwable ignored) { }
    }

    /** Samples the main thread's stack while it is blocked. Sleeping thread, two checks a second, silent when healthy. */
    private static void startWatcher() {
        try {
            Thread w = new Thread(new Runnable() {
                @Override public void run() {
                    boolean dumped = false;
                    while (true) {
                        try { Thread.sleep(500L); } catch (InterruptedException e) { return; }
                        try {
                            long b = beat;
                            if (b == 0L) continue;                                   // the app has not ticked yet
                            long late = android.os.SystemClock.uptimeMillis() - b - 1000L;
                            if (late > 1500L && !dumped) {
                                dumped = true;
                                ZgLog.w("mainthread", "stall_ms=" + late + " blocked_at=" + mainStack());
                            } else if (late < 800L) {
                                dumped = false;
                            }
                        } catch (Throwable ignored) { }
                    }
                }
            }, "zg-mainthread-watch");
            w.setDaemon(true);
            w.setPriority(Thread.MIN_PRIORITY);
            w.start();
        } catch (Throwable ignored) { }
    }

    /** The top frames of the main thread right now: class.method(file:line), so a report names the blocking call. */
    private static String mainStack() {
        try {
            Thread mt = android.os.Looper.getMainLooper().getThread();
            StackTraceElement[] st = mt.getStackTrace();
            StringBuilder sb = new StringBuilder();
            int added = 0;
            for (StackTraceElement e : st) {
                String cn = e.getClassName();
                if (cn.startsWith("android.os.") || cn.startsWith("java.lang.") || cn.startsWith("com.android.internal.")) continue;
                if (added > 0) sb.append(" < ");
                sb.append(cn).append('.').append(e.getMethodName()).append('(').append(e.getFileName()).append(':').append(e.getLineNumber()).append(')');
                if (++added >= 8) break;
            }
            return added == 0 ? "unknown" : sb.toString();
        } catch (Throwable t) { return "unknown"; }
    }
}
