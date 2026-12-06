package com.sanasoftware.zamangames;

import static org.junit.Assert.*;
import org.junit.Test;

public class Ps3FirmwareTest {
    static final String MD5A = "a2b60b6ac1d2e49e230144345616927c", MD5B = "0123456789abcdef0123456789abcdef";
    static final String REAL = "# US\n"
        + "Dest=84;CompatibleSystemSoftwareVersion=4.9300-;\n"
        + "Dest=84;IncrementalUpdateVersion=00010b72-00010b72;ImageVersion=00010b94;SystemSoftwareVersion=4.9300;CDN=http://dus01.ps3.update.playstation.net/update/ps3/image/us/2026_0318_" + MD5A + "/PS3PATCH.PUP;CDN_Timeout=30;\n"
        + "Dest=84;ImageVersion=00010b94;SystemSoftwareVersion=4.9300;CDN=http://dus01.ps3.update.playstation.net/update/ps3/image/us/2026_0318_" + MD5A + "/PS3UPDAT.PUP;CDN_Timeout=30;\n";

    private static String line(String ver, String md5) {
        return "Dest=84;ImageVersion=" + ver + ";SystemSoftwareVersion=x;CDN=http://dus01.ps3.update.playstation.net/update/ps3/image/us/2026_0101_" + md5 + "/PS3UPDAT.PUP;CDN_Timeout=30;\n";
    }

    @Test public void realListGivesFullImageNotPatch() {
        String[] u = Ps3Firmware.parseList(REAL);
        assertNotNull(u);
        assertTrue(u[0].endsWith("/PS3UPDAT.PUP"));
        assertEquals(MD5A, u[1]);
        assertEquals("10b94", u[2]);
    }

    @Test public void newestImageVersionWinsWhateverTheOrder() {
        String[] a = Ps3Firmware.parseList(line("00010b94", MD5A) + line("00010c00", MD5B));
        String[] b = Ps3Firmware.parseList(line("00010c00", MD5B) + line("00010b94", MD5A));
        assertEquals(MD5B, a[1]); assertEquals(MD5B, b[1]);
        assertEquals("10c00", a[2]);
    }

    @Test public void patchOnlyOrEmptyOrNullGivesNull() {
        assertNull(Ps3Firmware.parseList(REAL.replaceAll("(?m)^.*PS3UPDAT.*\\n", "")));
        assertNull(Ps3Firmware.parseList(""));
        assertNull(Ps3Firmware.parseList(null));
    }

    @Test public void foreignHostOrBadMd5IsRejected() {
        assertNull(Ps3Firmware.parseList(line("00010b94", MD5A).replace("dus01.ps3.update.playstation.net", "evil.example.com")));
        assertNull(Ps3Firmware.parseList(line("00010b94", MD5A).replace("playstation.net", "playstation.net.evil.com")));
        assertNull(Ps3Firmware.parseList(line("00010b94", "zz")));
    }

    @Test public void errorCodesAreSpecific() {
        assertEquals("fw_list", Ps3Firmware.errorCode("list"));
        assertEquals("fw_size", Ps3Firmware.errorCode("size"));
        assertEquals("fw_magic", Ps3Firmware.errorCode("magic"));
        assertEquals("fw_md5", Ps3Firmware.errorCode("md5"));
        assertEquals("network", Ps3Firmware.errorCode("network"));
    }
}
