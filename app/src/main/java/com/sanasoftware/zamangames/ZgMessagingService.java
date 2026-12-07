package com.sanasoftware.zamangames;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

/**
 * Receives the update push. When the app is in the background or closed the system draws the
 * notification itself; in the foreground we draw the same one the periodic check draws.
 */
public class ZgMessagingService extends FirebaseMessagingService {
    @Override public void onNewToken(String token) { ZgFcm.sync(this); }

    @Override public void onMessageReceived(RemoteMessage m) {
        try {
            String name = m.getData().get("name");
            String code = m.getData().get("code");
            int c = 0;
            try { c = Integer.parseInt(code == null ? "" : code.trim()); } catch (Exception ignored) { }
            ZgLog.w("push", "push received code=" + c + " name=" + name);
            UpdateJobService.showUpdate(this, name == null ? "" : name, c);
        } catch (Throwable t) { ZgLog.w("push", "push handle failed: " + t.getClass().getSimpleName()); }
    }
}
