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
    static final int TEST_ID = 4499;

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

    /** Records that a notification was really drawn, so the updates screen can show when and for which version. */
    static void markShown(Context c, int code) {
        try { c.getSharedPreferences("zg_upd", Context.MODE_PRIVATE).edit().putLong("shownAt", System.currentTimeMillis()).putInt("shownCode", code).apply(); } catch (Throwable ignored) { }
    }

    /**
     * A notification the app raises for itself. No server, no topic, no Firebase: if this one does not appear,
     * the problem is the phone's permission or channel, not the delivery.
     */
    static boolean showTest(Context c) {
        try {
            if (!notificationsAllowed(c)) return false;
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "تحديثات", NotificationManager.IMPORTANCE_HIGH));
            Intent i = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            String body = "لو شفت الرسالة دي يبقى إذن الإشعارات وقناة «تحديثات» شغالين على موبايلك. لو مظهرتش، المشكلة في إذن الإشعارات مش في السيرفر.";
            Notification n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_mono)
                .setLargeIcon(logoBitmap(c))
                .setColor(0xFF2F81F7)
                .setContentTitle("إشعار تجريبي من ألعاب زمان")
                .setContentText("لو شفت دي يبقى الإشعارات شغالة على موبايلك.")
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setPriority(Notification.PRIORITY_HIGH)
                .setContentIntent(pi).setAutoCancel(true)
                .build();
            nm.notify(TEST_ID, n);
            ZgLog.w("push", "test notification shown");
            return true;
        } catch (Throwable t) { ZgLog.w("push", "test notification failed: " + t.getClass().getSimpleName()); return false; }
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

    /**
     * The honest record of the last attempt: is the notification actually in the system tray (getActiveNotifications),
     * and what importance does our channel really have. notify() can return with nothing on screen, which is exactly
     * what made the old «ظهر» line claim a notification that was not there.
     */
    static void recordTray(Context c, int code) {
        try {
            SharedPreferences sp = c.getSharedPreferences("zg_upd", Context.MODE_PRIVATE);
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            boolean active = false;
            try {
                android.service.notification.StatusBarNotification[] all = nm.getActiveNotifications();
                if (all != null) for (android.service.notification.StatusBarNotification s : all) if (s.getId() == JOB_ID) { active = true; break; }
            } catch (Throwable ignored) { }
            int imp = -1;
            try { NotificationChannel ch = nm.getNotificationChannel(CHANNEL); if (ch != null) imp = ch.getImportance(); } catch (Throwable ignored) { }
            sp.edit().putLong("trayAt", System.currentTimeMillis()).putInt("trayCode", code).putBoolean("trayOk", active).putInt("chanImp", imp).apply();
            ZgLog.w("update", "tray active=" + active + " chanImp=" + imp + " code=" + code);
        } catch (Throwable t) { ZgLog.w("update", "tray check failed: " + t.getClass().getSimpleName()); }
    }

    /** Draws the update notification. The push, the open-time check and the 6-hourly worker all go through here, so they look the same. */
    static void showUpdate(Context c, String name, int code) { showUpdate(c, name, code, false, 0); }

    /** Same notification with the APK size, when the caller knows it (the periodic check reads it from the manifest). */
    static void showUpdate(Context c, String name, int code, long sizeBytes) { showUpdate(c, name, code, false, sizeBytes); }

    /** "الحجم 33 ميجا" or "" when the size is unknown. Pure, so the wording is unit tested. */
    static String sizeText(long bytes) { return bytes <= 0 ? "" : "الحجم " + Math.round(bytes / 1000000.0) + " ميجا"; }

    /**
     * force=true is the manual test push (data test=1): it skips the "already announced" check so a test always
     * draws the same banner the user will really see. A test never lowers the recorded version and never skips the
     * notification permission. The normal path is unchanged: a newer code always shows, the same code never nags twice.
     */
    static void showUpdate(Context c, String name, int code, boolean force) { showUpdate(c, name, code, force, 0); }

    static void showUpdate(Context c, String name, int code, boolean force, long sizeBytes) {
        try {
            SharedPreferences sp = c.getSharedPreferences("zg_upd", Context.MODE_PRIVATE);
            int lastAnnounced = sp.getInt("notified", 0);
            if (!force && !shouldNotify(lastAnnounced, code)) { ZgLog.w("update", "notif skipped already told code=" + code + " last=" + lastAnnounced); return; }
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
            String size = sizeText(sizeBytes);
            String big = line1 + (cur.isEmpty() ? "" : "\nعندك دلوقتي \u2066" + cur + "\u2069.") + (size.isEmpty() ? "" : "\n" + size + ".");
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
                .addAction(new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(c, R.drawable.ic_zg_download), "حدّث", pi).build())
                .addAction(new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(c, R.drawable.ic_zg_later), "بعدين", later).build())
                .build();
            nm.notify(JOB_ID, n);
            recordTray(c, code);   // ask the system whether it is really there, instead of trusting our own call
            markShown(c, code);
            if (code > lastAnnounced) markAnnounced(c, code);   // a test push never rewinds the record
            sp.edit().remove("wanted").apply();
            ZgLog.w("update", "notif shown code=" + code + " name=" + name + (force ? " test=1" : ""));
        } catch (Throwable t) { ZgLog.w("update", "notif failed: " + t.getClass().getSimpleName()); }
    }
}
