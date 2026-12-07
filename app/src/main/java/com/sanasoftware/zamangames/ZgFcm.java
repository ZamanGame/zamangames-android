package com.sanasoftware.zamangames;

import android.content.Context;

import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.FirebaseMessaging;

/**
 * Update pushes over one FCM topic (zg_updates): the CI sends a single message per release and every
 * device on the topic gets it in the same second, with no server of ours and no token storage.
 *
 * The Firebase values live in res/values/zg_fcm.xml. While they are empty this class does nothing and
 * the only check left is the one the app runs when it opens, which is also what devices without Google
 * Play services use.
 */
final class ZgFcm {
    static final String TOPIC = "zg_updates";

    private ZgFcm() { }

    static boolean configured(Context c) {
        try {
            return !c.getString(R.string.zg_fcm_api_key).isEmpty() && !c.getString(R.string.zg_fcm_app_id).isEmpty();
        } catch (Exception e) { return false; }
    }

    private static boolean init(Context c) {
        try {
            if (!configured(c)) return false;
            if (FirebaseApp.getApps(c).isEmpty()) {
                FirebaseApp.initializeApp(c, new FirebaseOptions.Builder()
                    .setApplicationId(c.getString(R.string.zg_fcm_app_id))
                    .setApiKey(c.getString(R.string.zg_fcm_api_key))
                    .setProjectId(c.getString(R.string.zg_fcm_project_id))
                    .setGcmSenderId(c.getString(R.string.zg_fcm_sender_id))
                    .build());
            }
            return true;
        } catch (Throwable t) { ZgLog.w("push", "init failed: " + t.getClass().getSimpleName()); return false; }
    }

    interface Cb { void done(boolean ok, String detail); }

    private static android.content.SharedPreferences sp(Context c) {
        return c.getSharedPreferences("zg_push", Context.MODE_PRIVATE);
    }

    /**
     * Subscribes now and records the real outcome, so the updates screen can show what happened and when.
     * The system gives no way to ask "am I on this topic", so the app remembers its own last attempt.
     */
    static void subscribeNow(Context c, Cb cb) {
        if (!init(c)) { sp(c).edit().putString("sub", "no-firebase").putLong("subAt", System.currentTimeMillis()).apply(); if (cb != null) cb.done(false, "no-firebase"); return; }
        try {
            FirebaseMessaging.getInstance().subscribeToTopic(TOPIC)
                .addOnSuccessListener(v -> { sp(c).edit().putString("sub", "ok").putLong("subAt", System.currentTimeMillis()).apply(); ZgLog.w("push", "topic subscribe ok"); if (cb != null) cb.done(true, "ok"); })
                .addOnFailureListener(e -> { String d = e.getClass().getSimpleName(); sp(c).edit().putString("sub", d).putLong("subAt", System.currentTimeMillis()).apply(); ZgLog.w("push", "topic subscribe failed: " + d); if (cb != null) cb.done(false, d); });
        } catch (Throwable t) {
            String d = t.getClass().getSimpleName();
            sp(c).edit().putString("sub", d).putLong("subAt", System.currentTimeMillis()).apply();
            ZgLog.w("push", "topic subscribe threw: " + d);
            if (cb != null) cb.done(false, d);
        }
    }

    /** Asks the system for the device's FCM token in the background and records whether one exists. */
    static void refreshToken(Context c) {
        if (!init(c)) { sp(c).edit().putString("tok", "no-firebase").putLong("tokAt", System.currentTimeMillis()).apply(); return; }
        try {
            FirebaseMessaging.getInstance().getToken()
                .addOnSuccessListener(t -> sp(c).edit().putString("tok", t == null || t.isEmpty() ? "empty" : "ok").putLong("tokAt", System.currentTimeMillis()).apply())
                .addOnFailureListener(e -> sp(c).edit().putString("tok", e.getClass().getSimpleName()).putLong("tokAt", System.currentTimeMillis()).apply());
        } catch (Throwable t) { sp(c).edit().putString("tok", t.getClass().getSimpleName()).putLong("tokAt", System.currentTimeMillis()).apply(); }
    }

    /** Subscribes or unsubscribes the device to the update topic, following the settings switch. */
    static void sync(Context c) {
        if (!init(c)) return;
        boolean on = ZgUpdateNotify.enabled(c);
        try {
            FirebaseMessaging fm = FirebaseMessaging.getInstance();
            if (on) fm.subscribeToTopic(TOPIC).addOnSuccessListener(v -> ZgLog.w("push", "topic subscribe ok"))
                    .addOnFailureListener(e -> ZgLog.w("push", "topic subscribe failed: " + e.getClass().getSimpleName()));
            else fm.unsubscribeFromTopic(TOPIC).addOnSuccessListener(v -> ZgLog.w("push", "topic unsubscribe ok"))
                    .addOnFailureListener(e -> ZgLog.w("push", "topic unsubscribe failed: " + e.getClass().getSimpleName()));
        } catch (Throwable t) { ZgLog.w("push", "topic call failed: " + t.getClass().getSimpleName()); }
    }
}
