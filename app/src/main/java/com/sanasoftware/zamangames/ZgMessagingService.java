package com.sanasoftware.zamangames;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

/**
 * Receives the update push (data only) and draws the notification itself, so a push and the check the
 * app runs when it opens look exactly the same.
 */
public class ZgMessagingService extends FirebaseMessagingService {
    @Override public void onNewToken(String token) { ZgFcm.sync(this); }

    @Override public void onMessageReceived(RemoteMessage m) {
        try {
            String name = m.getData().get("name");
            String code = m.getData().get("code");
            int c = 0;
            try { c = Integer.parseInt(code == null ? "" : code.trim()); } catch (Exception ignored) { }
            boolean test = "1".equals(m.getData().get("test"));   // manual test push: draw the banner even if this version was already announced
            ZgLog.w("push", "push received code=" + c + " name=" + name + (test ? " test=1" : ""));
            try { getSharedPreferences("zg_upd", MODE_PRIVATE).edit().putLong("pushAt", System.currentTimeMillis()).putInt("pushCode", c).apply(); } catch (Throwable ignored) { }
            ZgUpdateNotify.showUpdate(this, name == null ? "" : name, c, test);
        } catch (Throwable t) { ZgLog.w("push", "push handle failed: " + t.getClass().getSimpleName()); }
    }
}
