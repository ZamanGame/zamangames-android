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
import org.json.JSONObject;

/** Background check (about every 3 hours, only with network): same manifest as the in-app check. Shows one notification per new version. */
public class UpdateJobService extends JobService {
    static final int JOB_ID = 4401;
    static final String CHANNEL = "zg_updates";

    static final int ONCE_ID = 4402;
    static final long PERIOD = 3L * 3600 * 1000;

    static void schedule(Context c) {
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            JobInfo cur = js.getPendingJob(JOB_ID);
            if (cur == null || cur.getIntervalMillis() != PERIOD || !cur.isPersisted()) {
                JobInfo.Builder b = new JobInfo.Builder(JOB_ID, new ComponentName(c, UpdateJobService.class))
                    .setPeriodic(PERIOD).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setRequiresBatteryNotLow(true);
                try { b.setPersisted(true); } catch (Exception ignored) { }
                js.schedule(b.build());
            }
            // one early check a couple of minutes after the app opens (does not wait for the 3-hour cycle)
            if (js.getPendingJob(ONCE_ID) == null)
                js.schedule(new JobInfo.Builder(ONCE_ID, new ComponentName(c, UpdateJobService.class))
                    .setMinimumLatency(120_000).setOverrideDeadline(30 * 60_000).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build());
        } catch (Exception e) { ZgLog.w("update", "schedule failed: " + e.getClass().getSimpleName()); }
    }

    @Override public boolean onStartJob(final JobParameters p) {
        new Thread(() -> { try { check(getApplicationContext()); } catch (Exception e) { ZgLog.w("update", "bg check failed: " + e.getClass().getSimpleName()); } jobFinished(p, false); }).start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters p) { return false; }

    static void check(Context c) throws Exception {
        java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(UpdateCheck.MANIFEST_URL).openConnection();
        h.setConnectTimeout(8000); h.setReadTimeout(8000); h.setInstanceFollowRedirects(true);
        if (h.getResponseCode() != 200) return;
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        try (java.io.InputStream in = h.getInputStream()) {
            byte[] buf = new byte[4096]; int n, tot = 0;
            while ((n = in.read(buf)) > 0) { tot += n; if (tot > 200_000) return; bo.write(buf, 0, n); }
        }
        int cur = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
        try { CoreStore.syncRemote(c); } catch (Exception ignored) { }
        JSONObject r = UpdateCheck.parse(bo.toString("UTF-8"), cur);
        if (!r.optBoolean("newer")) return;
        int code = r.optInt("code", 0);
        SharedPreferences sp = c.getSharedPreferences("zg_upd", Context.MODE_PRIVATE);
        if (code <= 0 || sp.getInt("notified", 0) >= code) return;
        if (android.os.Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "تحديثات التطبيق", NotificationManager.IMPORTANCE_DEFAULT));
        Intent i = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String name = r.optString("name", "");
        Notification n = new Notification.Builder(c, CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("تحديث جديد متاح").setContentText("ألعاب زمان " + name + ". دوس هنا وحدّث.")
            .setContentIntent(pi).setAutoCancel(true).build();
        nm.notify(JOB_ID, n);
        sp.edit().putInt("notified", code).apply();
    }
}
