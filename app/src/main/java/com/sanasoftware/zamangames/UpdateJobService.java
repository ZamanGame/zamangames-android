package com.sanasoftware.zamangames;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.PowerManager;
import org.json.JSONObject;

/**
 * Background update check (every 6 hours, network only): reads the same manifest as the in-app check and shows one
 * notification per new version. Every run writes one line to the log with the state that decides whether a
 * notification can appear (permission, Doze, battery exemption), so a quiet phone can be told apart from a silent skip.
 */
public class UpdateJobService extends JobService {
    static final int JOB_ID = 4401;
    static final String CHANNEL = "zg_updates";

    static final int ONCE_ID = 4402;
    static final long PERIOD = 6L * 3600 * 1000;

    /** The settings switch «نبّهني بالتحديثات وأنا مش شغال». On by default. */
    static boolean enabled(Context c) {
        try { return c.getSharedPreferences("zaman", Context.MODE_PRIVATE).getBoolean("updateNotify", true); } catch (Exception e) { return true; }
    }

    static boolean notificationsAllowed(Context c) {
        try {
            if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) return false;
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            return nm == null || nm.areNotificationsEnabled();
        } catch (Exception e) { return false; }
    }

    static void schedule(Context c) {
        JobScheduler js;
        try { js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE); } catch (Exception e) { return; }
        if (js == null) return;
        if (!enabled(c)) { cancel(c); return; }
        // each job is scheduled on its own, so one refused job does not stop the other (Android 16 threw SecurityException for the whole block on a Samsung A15)
        try {
            JobInfo cur = js.getPendingJob(JOB_ID);
            if (cur == null || cur.getIntervalMillis() != PERIOD || !cur.isPersisted()) {
                try {
                    js.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(c, UpdateJobService.class))
                        .setPeriodic(PERIOD).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setRequiresBatteryNotLow(true).setPersisted(true).build());
                } catch (SecurityException se) {
                    ZgLog.w("update", "periodic persisted refused: " + se.getMessage());
                    js.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(c, UpdateJobService.class))
                        .setPeriodic(PERIOD).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setRequiresBatteryNotLow(true).build());
                }
            }
        } catch (Exception e) { ZgLog.w("update", "periodic schedule failed: " + e.getClass().getSimpleName() + " " + e.getMessage()); }
        // one early check a couple of minutes after the app opens (does not wait for the 6-hour cycle)
        try {
            if (js.getPendingJob(ONCE_ID) == null)
                js.schedule(new JobInfo.Builder(ONCE_ID, new ComponentName(c, UpdateJobService.class))
                    .setMinimumLatency(120_000).setOverrideDeadline(30 * 60_000).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build());
        } catch (Exception e) { ZgLog.w("update", "early check schedule failed: " + e.getClass().getSimpleName() + " " + e.getMessage()); }
    }

    /** Stops both background jobs (the switch was turned off). */
    static void cancel(Context c) {
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) { js.cancel(JOB_ID); js.cancel(ONCE_ID); }
        } catch (Exception e) { ZgLog.w("update", "bg cancel failed: " + e.getClass().getSimpleName()); }
    }

    @Override public boolean onStartJob(final JobParameters p) {
        new Thread(() -> {
            Context c = getApplicationContext();
            SharedPreferences sp = c.getSharedPreferences("zg_upd", Context.MODE_PRIVATE);
            sp.edit().putLong("last_run", System.currentTimeMillis()).apply();
            try { check(c); } catch (Exception e) { ZgLog.w("update", "bg check failed: " + e.getClass().getSimpleName()); }
            jobFinished(p, false);
        }).start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters p) { return false; }

    static void check(Context c) throws Exception {
        int cur = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        boolean idle = pm != null && pm.isDeviceIdleMode();
        boolean exempt = pm != null && pm.isIgnoringBatteryOptimizations(c.getPackageName());
        boolean notif = notificationsAllowed(c);
        // one line per run: proves the job actually fires and records what could stop the notification
        ZgLog.w("update", "bg run installed=" + cur + " notif=" + (notif ? "on" : "off") + " idle=" + idle + " battexempt=" + exempt);

        java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(UpdateCheck.MANIFEST_URL).openConnection();
        h.setConnectTimeout(5000); h.setReadTimeout(5000); h.setInstanceFollowRedirects(true);
        if (h.getResponseCode() != 200) return;
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        try (java.io.InputStream in = h.getInputStream()) {
            byte[] buf = new byte[4096]; int n, tot = 0;
            while ((n = in.read(buf)) > 0) { tot += n; if (tot > 200_000) return; bo.write(buf, 0, n); }
        }
        String bodyTxt = bo.toString("UTF-8");
        String ctype = String.valueOf(h.getContentType()).toLowerCase(java.util.Locale.ROOT);
        if (!bodyTxt.trim().startsWith("{")) { ZgLog.w("update", "bg check: response is not a manifest ctype=" + ctype + " bytes=" + bo.size()); return; }
        try { CoreStore.syncRemote(c); } catch (Exception ignored) { }
        JSONObject r = UpdateCheck.parse(bodyTxt, cur);
        int code = r.optInt("code", 0);
        String name = r.optString("name", "");
        boolean newer = r.optBoolean("newer");
        SharedPreferences sp = c.getSharedPreferences("zg_upd", Context.MODE_PRIVATE);
        sp.edit().putInt("last_remote", code).putBoolean("last_newer", newer).apply();
        ZgLog.w("update", "bg result installed=" + cur + " remote=" + code + " name=" + name + " newer=" + newer);
        if (!newer || code <= 0) return;
        showUpdate(c, name, code);
    }

    /** Draws the update notification. Both the periodic check and the FCM push go through here, so they look the same. */
    static void showUpdate(Context c, String name, int code) {
        try {
            SharedPreferences sp = c.getSharedPreferences("zg_upd", Context.MODE_PRIVATE);
            if (code > 0 && sp.getInt("notified", 0) >= code) { ZgLog.w("update", "notif skipped already told code=" + code); return; }
            if (!notificationsAllowed(c)) { ZgLog.w("update", "notif skipped notifications off code=" + code); return; }
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "تحديثات", NotificationManager.IMPORTANCE_HIGH));
            Intent i = new Intent(c, MainActivity.class).putExtra("zg_open", "update")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification n = new Notification.Builder(c, CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("فيه نسخة جديدة من ألعاب زمان").setContentText("النسخة " + name + " جاهزة. دوس هنا وحدّث.")
                .setContentIntent(pi).setAutoCancel(true).build();
            nm.notify(JOB_ID, n);
            if (code > 0) sp.edit().putInt("notified", code).apply();
            ZgLog.w("update", "notif shown code=" + code + " name=" + name);
        } catch (Throwable t) { ZgLog.w("update", "notif failed: " + t.getClass().getSimpleName()); }
    }
}
