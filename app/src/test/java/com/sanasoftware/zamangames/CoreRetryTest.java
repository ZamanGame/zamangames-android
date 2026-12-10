package com.sanasoftware.zamangames;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The rule behind "retry quietly": a transient failure that the next attempt fixes must not be printed as a failure,
 * and only an exhausted retry loop counts as one. Written after a real report showed
 * "install snes9x exc java.net.UnknownHostException ... attempt 1/4 -> error" for a download that later succeeded.
 */
public class CoreRetryTest {

    @Test public void fourAttemptsWithGrowingWaits() {
        assertEquals(4, CoreRetry.attempts());
        assertEquals(0L, CoreRetry.waitMs(0));
        assertEquals(1000L, CoreRetry.waitMs(1));
        assertEquals(3000L, CoreRetry.waitMs(2));
        assertEquals(6000L, CoreRetry.waitMs(3));
        assertEquals(0L, CoreRetry.waitMs(4));
        assertTrue(CoreRetry.waitMs(3) > CoreRetry.waitMs(2));
    }

    @Test public void onlyTheLastAttemptPrintsTheException() {
        assertFalse(CoreRetry.logDetail(0));
        assertFalse(CoreRetry.logDetail(1));
        assertFalse(CoreRetry.logDetail(2));
        assertTrue(CoreRetry.logDetail(3));
    }

    @Test public void retryableCoversTransientFailuresOnly() {
        for (String r : new String[]{"error", "timeout", "nofile", "size", "sha", "elf", "move"}) {
            assertTrue(r + " must be retried", CoreRetry.retryable(r));
        }
        for (String r : new String[]{"ok", "same", "play", "skip"}) {
            assertFalse(r + " must not be retried", CoreRetry.retryable(r));
        }
    }
}
