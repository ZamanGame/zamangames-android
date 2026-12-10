package com.sanasoftware.zamangames;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.TimeUnit;

/**
 * The update check that needs no server, no key and no paid service: every 6 hours WorkManager wakes the app,
 * reads the same public manifest.json the app already reads when it opens, and raises the ordinary update
 * notification when the manifest offers a newer versionCode. WorkManager handles doze and the network
 * constraint, so this never fights the battery saver.
 *
 * Silence is the default: nothing is drawn when the user switched the notification setting off, when the
 * phone has notifications off for the app, or when this version was already announced (the same "notified"
 * record the push and the open-time prompt use).
 */
public final class ZgUpdateWorker extends Worker {
    static final String UNIQUE = "zg_update_check";
    private static final long EVERY_HOURS = 6;

    public ZgUpdateWorker(@NonNull Context context, @NonNull WorkerParameters params) { super(context, params); }

    /** Schedules the periodic check once. Safe to call on every launch: the same unique work is replaced, not stacked. */
    static void schedule(Context c) {
        try {
            if (!ZgUpdateNotify.enabled(c)) { cancel(c); return; }
            Constraints k = new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
            PeriodicWorkRequest w = new PeriodicWorkRequest.Builder(ZgUpdateWorker.class, EVERY_HOURS, TimeUnit.HOURS)
                .setConstraints(k)
                .setBackoffCriteria(BackoffPolicy.LINEAR, 15, TimeUnit.MINUTES)
                .build();
            WorkManager.getInstance(c).enqueueUniquePeriodicWork(UNIQUE, ExistingPeriodicWorkPolicy.UPDATE, w);
            ZgLog.w("update", "periodic check scheduled every " + EVERY_HOURS + "h");
        } catch (Throwable t) { ZgLog.w("update", "periodic schedule failed: " + t.getClass().getSimpleName()); }
    }

    /** The user turned the setting off: nothing should keep waking the device. */
    static void cancel(Context c) {
        try { WorkManager.getInstance(c).cancelUniqueWork(UNIQUE); ZgLog.w("update", "periodic check cancelled"); } catch (Throwable t) { ZgLog.w("update", "periodic cancel failed: " + t.getClass().getSimpleName()); }
    }

    @NonNull
    @Override
    public Result doWork() {
        Context c = getApplicationContext();
        try {
            if (!ZgUpdateNotify.enabled(c)) { ZgLog.w("update", "periodic skipped setting off"); return Result.success(); }
            if (!ZgUpdateNotify.notificationsAllowed(c)) { ZgLog.w("update", "periodic skipped notifications off"); return Result.success(); }
            String body = fetch(c);
            if (body == null) { ZgLog.w("update", "periodic offline retry_in=15m"); return mayTryAgain(c) ? Result.retry() : Result.success(); }
            int cur = 0;
            try { cur = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode; } catch (Throwable ignored) { }
            JSONObject r = UpdateCheck.parse(body, cur);
            try { c.getSharedPreferences("zg_upd", Context.MODE_PRIVATE).edit().putLong("checkAt", System.currentTimeMillis()).apply(); } catch (Throwable ignored) { }
            if (!r.optBoolean("newer")) { ZgLog.w("update", "periodic up to date installed=" + cur); return Result.success(); }
            ZgUpdateNotify.showUpdate(c, r.optString("name", ""), r.optInt("code", 0), r.optLong("size", 0));
            ZgLog.w("update", "periodic newer code=" + r.optInt("code", 0) + " name=" + r.optString("name", ""));
            return Result.success();
        } catch (Throwable t) {
            ZgLog.w("update", "periodic failed: " + t.getClass().getSimpleName());
            return Result.success();
        }
    }

    /** The manifest text, or null (offline, not published, too big). Never throws. Two attempts, then the last known manifest. */
    private static String fetch(Context c) {
        String body = null;
        for (int attempt = 1; attempt <= 2 && body == null; attempt++) {
            body = UpdateCheck.fetch(attempt == 1 ? 6000 : 10000);
        }
        android.content.SharedPreferences p = c.getSharedPreferences("zaman", Context.MODE_PRIVATE);
        if (body == null) {
            String cached = p.getString("updManifest", "");
            long at = p.getLong("updManifestAt", 0);
            long age = System.currentTimeMillis() - at;
            if (!cached.isEmpty() && at > 0 && age >= 0 && age < 7L * 24 * 3600 * 1000) {
                ZgLog.w("update", "periodic using cached manifest age_ms=" + age);
                return cached;
            }
            return null;
        }
        p.edit().putString("updManifest", body).putLong("updManifestAt", System.currentTimeMillis()).apply();
        return body;
    }

    /** Attempts are capped per day so a failing host never turns into a request loop. */
    private static final int ATTEMPTS_PER_DAY = 8;

    private static boolean mayTryAgain(Context c) {
        android.content.SharedPreferences p = c.getSharedPreferences("zaman", Context.MODE_PRIVATE);
        String today = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(new java.util.Date());
        if (!today.equals(p.getString("updAttDay", ""))) { p.edit().putString("updAttDay", today).putInt("updAttN", 0).apply(); }
        int n = p.getInt("updAttN", 0);
        if (n >= ATTEMPTS_PER_DAY) return false;
        p.edit().putInt("updAttN", n + 1).apply();
        return true;
    }
}
