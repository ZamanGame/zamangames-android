package com.sanasoftware.zamangames;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/**
 * The update notification. Two things raise it and they share one record: the FCM push (primary) and the
 * check the app runs the moment it opens. There is no periodic background job any more, so nothing wakes
 * the device on a timer.
 */
final class ZgUpdateNotify {
    static final String CHANNEL = "zg_updates";
    static final int JOB_ID = 4401;

    private ZgUpdateNotify() { }

    /** The settings switch «نبّهني بالتحديثات وأنا مش شغال»: on by default, and it is what subscribes the device. */
    static boolean enabled(Context c) {
        try { return c.getSharedPreferences("zaman", Context.MODE_PRIVATE).getBoolean("updateNotify", true); } catch (Exception e) { return true; }
    }

    static boolean notificationsAllowed(Context c) {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) return false;
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            return nm == null || nm.areNotificationsEnabled();
        } catch (Exception e) { return false; }
    }

    /**
     * True when a version should be announced. Both the push and the check on app open read and write the same
     * record (prefs zg_upd, key "notified"), so a version is announced once however it arrives.
     */
    static boolean shouldNotify(int lastAnnounced, int code) { return code > 0 && code > lastAnnounced; }

    /** Records a version as already announced: shown by the push, or by the in-app prompt. */
    static void markAnnounced(Context c, int code) {
        try {
            if (code > 0) c.getSharedPreferences("zg_upd", Context.MODE_PRIVATE).edit().putInt("notified", code).apply();
        } catch (Throwable ignored) { }
    }

    /** The app logo (Z of squares) on a navy tile: the notification's large icon. */
    private static android.graphics.Bitmap logoBitmap(Context c) {
        try {
            int size = Math.round(48 * c.getResources().getDisplayMetrics().density);
            android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv = new android.graphics.Canvas(bmp);
            android.graphics.Paint bg = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            bg.setColor(0xFF0B2A55);
            cv.drawRoundRect(0, 0, size, size, size * 0.22f, size * 0.22f, bg);
            android.graphics.drawable.Drawable d = c.getResources().getDrawable(R.drawable.ic_launcher_foreground, c.getTheme());
            int pad = Math.round(size * 0.16f);
            d.setBounds(pad, pad, size - pad, size - pad);
            d.draw(cv);
            return bmp;
        } catch (Throwable t) { ZgLog.w("update", "logo failed: " + t.getClass().getSimpleName()); return null; }
    }

    /** Draws the update notification. The push and the open-time check both go through here, so they look the same. */
    static void showUpdate(Context c, String name, int code) {
        try {
            SharedPreferences sp = c.getSharedPreferences("zg_upd", Context.MODE_PRIVATE);
            int lastAnnounced = sp.getInt("notified", 0);
            if (!shouldNotify(lastAnnounced, code)) { ZgLog.w("update", "notif skipped already told code=" + code + " last=" + lastAnnounced); return; }
            if (!notificationsAllowed(c)) {
                // notifications are off: remember the version so the app can ask for the permission with a clear button
                sp.edit().putInt("wanted", code).apply();
                ZgLog.w("update", "notif skipped notifications off code=" + code);
                return;
            }
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "تحديثات", NotificationManager.IMPORTANCE_HIGH));
            String cur = "";
            try { cur = String.valueOf(c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName); } catch (Exception ignored) { }
            Intent i = new Intent(c, MainActivity.class).putExtra("zg_open", "update").putExtra("code", String.valueOf(code))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            PendingIntent later = PendingIntent.getBroadcast(c, 1, new Intent(c, ZgDismissReceiver.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            String ltr = "\u2066" + name + "\u2069";   // LTR isolate: keeps 0.47.55-alpha readable inside Arabic
            String line1 = "النسخة " + ltr + " جاهزة. دوس تحديث.";
            String big = line1 + (cur.isEmpty() ? "" : "\nعندك دلوقتي \u2066" + cur + "\u2069.");
            android.graphics.Bitmap logo = logoBitmap(c);
            Notification n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_mono)
                .setLargeIcon(logo)
                .setColor(0xFF2F81F7)
                .setContentTitle("فيه نسخة جديدة من ألعاب زمان")
                .setContentText(line1)
                .setStyle(new Notification.BigTextStyle().bigText(big))
                .setPriority(Notification.PRIORITY_HIGH)
                .setContentIntent(pi).setAutoCancel(true)
                .addAction(new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(c, R.drawable.ic_launcher_mono), "حدّث", pi).build())
                .addAction(new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(c, R.drawable.ic_launcher_mono), "بعدين", later).build())
                .build();
            nm.notify(JOB_ID, n);
            markAnnounced(c, code);
            sp.edit().remove("wanted").apply();
            ZgLog.w("update", "notif shown code=" + code + " name=" + name);
        } catch (Throwable t) { ZgLog.w("update", "notif failed: " + t.getClass().getSimpleName()); }
    }
}
