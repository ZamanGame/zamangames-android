package com.sanasoftware.zamangames;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** «بعدين» on the update notification: dismiss the notification only. The version stays recorded as announced. */
public class ZgDismissReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        long t0 = android.os.SystemClock.uptimeMillis();
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(ZgUpdateNotify.JOB_ID);
            ZgLog.w("update", "notif dismissed by user");
        } catch (Throwable t) { ZgLog.w("update", "dismiss failed: " + t.getClass().getSimpleName()); }
        // A receiver has a few seconds before the system kills the process: keep it trivial and say so if it ever is not.
        long dt = android.os.SystemClock.uptimeMillis() - t0;
        if (dt > 500) ZgLog.w("update", "receiver slow_ms=" + dt + " receiver=dismiss");
    }
}
