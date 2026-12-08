package com.sanasoftware.zamangames;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The two rules the 6-hourly check relies on: announce a newer code once, and say the size the way the card does. */
public class ZgUpdateWorkerTest {

    @Test public void aNewerCodeIsAnnouncedOnlyOnce() {
        assertTrue(ZgUpdateNotify.shouldNotify(0, 150));
        assertTrue(ZgUpdateNotify.shouldNotify(150, 151));
        assertFalse(ZgUpdateNotify.shouldNotify(150, 150));
        assertFalse(ZgUpdateNotify.shouldNotify(151, 150));
        assertFalse(ZgUpdateNotify.shouldNotify(0, 0));
    }

    @Test public void theSizeReadsLikeTheUpdateCard() {
        assertEquals("الحجم 33 ميجا", ZgUpdateNotify.sizeText(33131367L));
        assertEquals("الحجم 1 ميجا", ZgUpdateNotify.sizeText(1401280L));
        assertEquals("", ZgUpdateNotify.sizeText(0));
        assertEquals("", ZgUpdateNotify.sizeText(-5));
    }
}
