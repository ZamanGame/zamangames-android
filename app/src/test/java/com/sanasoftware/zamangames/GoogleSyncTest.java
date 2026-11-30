package com.sanasoftware.zamangames;

import static org.junit.Assert.*;
import org.json.JSONObject;
import org.junit.Test;

public class GoogleSyncTest {
    @Test public void localLinksWinAndJunkIsDropped() throws Exception {
        JSONObject r = new JSONObject("{\"a\":\"https://r/a\",\"b\":\"https://r/b\",\"x\":\"javascript:1\",\"n\":5}");
        JSONObject l = new JSONObject("{\"b\":\"https://l/b\",\"c\":\"http://l/c\"}");
        JSONObject m = GoogleSync.mergeLinks(r, l);
        assertEquals("https://r/a", m.getString("a")); assertEquals("https://l/b", m.getString("b")); assertEquals("http://l/c", m.getString("c"));
        assertFalse(m.has("x")); assertFalse(m.has("n"));
    }
    @Test public void stateNames() {
        assertArrayEquals(new String[]{"1a2b3c", "slot2"}, GoogleSync.parseStateName("st~1a2b3c~slot2.state"));
        assertArrayEquals(new String[]{"-12ab", "auto"}, GoogleSync.parseStateName("st~-12ab~auto.state"));
        assertNull(GoogleSync.parseStateName("st~../x~auto.state"));
        assertNull(GoogleSync.parseStateName("st~1a~slot9.state"));
        assertNull(GoogleSync.parseStateName("zg-links.json"));
    }

    @Test public void pkceMatchesRfc7636Vector() {
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", GoogleSync.pkceChallenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"));
    }
    @Test public void randomTokensAreUrlSafeAndDifferent() {
        String a = GoogleSync.randomToken(48), b = GoogleSync.randomToken(48);
        assertEquals(64, a.length());
        assertTrue(a.matches("[A-Za-z0-9_-]+"));
        assertNotEquals(a, b);
        assertEquals(22, GoogleSync.randomToken(16).length());
    }
    @Test public void stateNameEdges() {
        assertNull(GoogleSync.parseStateName(null));
        assertNull(GoogleSync.parseStateName("st~~auto.state"));
        assertNull(GoogleSync.parseStateName("st~1a~auto~x.state"));
        assertNull(GoogleSync.parseStateName("st~1a~slot0.state"));
        assertNull(GoogleSync.parseStateName("st~1234567890~auto.state"));
        assertNull(GoogleSync.parseStateName("st~1a~auto.stat"));
        assertArrayEquals(new String[]{"0", "slot4"}, GoogleSync.parseStateName("st~0~slot4.state"));
    }
    @Test public void mergeLinksHandlesNullsAndEmpties() throws Exception {
        assertEquals(0, GoogleSync.mergeLinks(null, null).length());
        JSONObject only = GoogleSync.mergeLinks(null, new JSONObject("{\"a\":\"https://x\"}"));
        assertEquals("https://x", only.getString("a"));
        assertEquals(1, GoogleSync.mergeLinks(new JSONObject("{\"a\":\"https://x\"}"), new JSONObject()).length());
    }
}
