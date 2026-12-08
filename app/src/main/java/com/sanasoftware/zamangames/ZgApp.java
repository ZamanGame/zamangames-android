package com.sanasoftware.zamangames;

/**
 * Watches the main thread: a no-op posted every second measures how late it runs, so a stall long enough to become an
 * ANR shows up in the diagnostics feed as "mainthread stall_ms=..." instead of being guessed at.
 */
public class ZgApp extends android.app.Application {
    @Override public void onCreate() {
        super.onCreate();
        try {
            final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            final long[] last = {android.os.SystemClock.uptimeMillis()};
            Runnable tick = new Runnable() {
                @Override public void run() {
                    long now = android.os.SystemClock.uptimeMillis();
                    long late = now - last[0] - 1000L;
                    if (late > 1500L) {
                        try { ZgLog.w("mainthread", "stall_ms=" + late); } catch (Throwable ignored) { }
                    }
                    last[0] = now;
                    h.postDelayed(this, 1000L);
                }
            };
            h.postDelayed(tick, 1000L);
        } catch (Throwable ignored) { }
    }
}
