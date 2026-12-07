package com.sanasoftware.zamangames;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** «بعدين» on the update notification: dismiss the notification only. The version stays recorded as announced. */
public class ZgDismissReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(ZgUpdateNotify.JOB_ID);
            ZgLog.w("update", "notif dismissed by user");
        } catch (Throwable t) { ZgLog.w("update", "dismiss failed: " + t.getClass().getSimpleName()); }
    }
}
