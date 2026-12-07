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
