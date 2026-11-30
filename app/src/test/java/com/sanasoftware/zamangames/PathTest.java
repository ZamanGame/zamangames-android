package com.sanasoftware.zamangames;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import org.junit.Test;

public class PathTest {
    @Test public void primaryVolume() { assertEquals("/storage/emulated/0/Games/a.sfc", Bridge.docIdToPath("primary:Games/a.sfc")); }
    @Test public void primaryRoot() { assertEquals("/storage/emulated/0", Bridge.docIdToPath("primary:")); }
    @Test public void sdCard() { assertEquals("/storage/1A2B-3C4D/ROMs/x.nes", Bridge.docIdToPath("1A2B-3C4D:ROMs/x.nes")); }
    @Test public void rawPath() { assertEquals("/storage/emulated/0/Download/x.nes", Bridge.docIdToPath("raw:/storage/emulated/0/Download/x.nes")); }
    @Test public void unknownProviderIsRejected() { assertNull(Bridge.docIdToPath("msf:1234")); assertNull(Bridge.docIdToPath("raw")); assertNull(Bridge.docIdToPath("acct:Games")); }
    @Test public void dotDotIsRejected() { assertNull(Bridge.docIdToPath("primary:../x")); assertNull(Bridge.docIdToPath("raw:/a/../b")); }
    @Test public void playerDocIds() {
        assertEquals("primary:Games/a.cue", PlayerActivityPaths.docId("/storage/emulated/0/Games/a.cue"));
        assertEquals("1A2B-3C4D:x/y.gba", PlayerActivityPaths.docId("/storage/1A2B-3C4D/x/y.gba"));
        assertNull(PlayerActivityPaths.docId("/data/x.gba")); assertNull(PlayerActivityPaths.docId(null));
    }
}
