package com.sanasoftware.zamangames;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * One record decides whether a version is announced: prefs zg_upd key "notified".
 * The periodic check and the check the app runs when it opens both go through ZgUpdateNotify.shouldNotify,
 * so the order they arrive in never produces two notifications for the same version.
 */
public class UpdateNotifyTest {

    /** Push announces 0.47.55 first, then the check on app open sees the same version: silent. */
    @Test
    public void pushFirstThenOpenCheckIsSilent() {
        int lastAnnounced = 0;
        assertTrue(ZgUpdateNotify.shouldNotify(lastAnnounced, 138));
        lastAnnounced = 138;
        assertFalse(ZgUpdateNotify.shouldNotify(lastAnnounced, 138));
    }

    /** The open-time check announces 0.47.55 first, then the push arrives with the same version: silent. */
    @Test
    public void openCheckFirstThenPushIsSilent() {
        int lastAnnounced = 0;
        assertTrue(ZgUpdateNotify.shouldNotify(lastAnnounced, 138));
        lastAnnounced = 138;
        assertFalse(ZgUpdateNotify.shouldNotify(lastAnnounced, 138));
    }

    /** A newer version than the recorded one still gets through, whichever path brings it. */
    @Test
    public void newerVersionStillPasses() {
        assertTrue(ZgUpdateNotify.shouldNotify(138, 139));
        assertTrue(ZgUpdateNotify.shouldNotify(0, 138));
    }

    /** An older or unknown version never notifies. */
    @Test
    public void olderOrUnknownVersionNeverNotifies() {
        assertFalse(ZgUpdateNotify.shouldNotify(138, 137));
        assertFalse(ZgUpdateNotify.shouldNotify(0, 0));
        assertFalse(ZgUpdateNotify.shouldNotify(138, -1));
    }
}
