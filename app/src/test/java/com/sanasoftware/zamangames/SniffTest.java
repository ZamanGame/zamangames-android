package com.sanasoftware.zamangames;

import static org.junit.Assert.*;
import org.junit.Test;
import java.io.File;
import java.nio.file.Files;

public class SniffTest {
    private File tmp(String name, byte[] b) throws Exception { File f = File.createTempFile("zgs", name); Files.write(f.toPath(), b); f.deleteOnExit(); return f; }

    @Test public void pspIsoAndPbp() throws Exception {
        byte[] iso = new byte[100000];
        byte[] k = "PSP_GAME".getBytes();
        System.arraycopy(k, 0, iso, 40000, k.length);
        assertEquals("", Downloads.sniffSystem(tmp(".iso", iso)));   // a stray PSP_GAME string is not a disc: real ISOs are in DiscSniffTest
        assertEquals("", Downloads.sniffSystem(tmp(".iso", new byte[100000])));
        byte[] pbp = new byte[0x200];
        pbp[0x25] = 1;   // PSAR offset 0x100
        byte[] m = "PSISOIMG".getBytes();
        System.arraycopy(m, 0, pbp, 0x100, 8);
        assertEquals("psx", Downloads.sniffSystem(tmp(".pbp", pbp)));
        System.arraycopy("NPUMDIMG".getBytes(), 0, pbp, 0x100, 8);
        assertEquals("psp", Downloads.sniffSystem(tmp(".pbp", pbp)));
    }

    private byte[] chd(String tag) {
        byte[] b = new byte[300];
        System.arraycopy("MComprHD".getBytes(), 0, b, 0, 8);
        b[15] = 5;                       // version 5
        b[8 + 3] = 124;                  // header length
        b[48 + 7] = (byte) 200;          // first metadata entry at 200
        System.arraycopy(tag.getBytes(), 0, b, 200, 4);
        return b;
    }
    @Test public void chdHeaderTags() throws Exception {
        assertEquals("dc", Downloads.sniffSystem(tmp(".chd", chd("CHGD"))));
        assertEquals("dc", Downloads.sniffSystem(tmp(".chd", chd("CHGT"))));
        assertEquals("", Downloads.sniffSystem(tmp(".chd", chd("DVD "))));   // a DVD tag alone proves nothing: PSP, PS2, GC and Wii discs are all DVD style
        assertEquals("", Downloads.sniffSystem(tmp(".chd", chd("CHT2"))));
        assertEquals("", Downloads.sniffSystem(tmp(".chd", new byte[300])));
        byte[] bad = chd("DVD "); bad[15] = 4;
        assertEquals("", Downloads.sniffSystem(tmp(".chd", bad)));
        byte[] loop = chd("CHT2"); loop[200 + 15] = (byte) 200;   // next entry points to itself
        assertEquals("", Downloads.sniffSystem(tmp(".chd", loop)));
    }

    private File res(String n) throws Exception {
        try (java.io.InputStream in = getClass().getResourceAsStream("/" + n)) { return tmp(".chd", in.readAllBytes()); }
    }
    @Test public void chdContentDetection() throws Exception {
        assertEquals("ps2", Downloads.sniffSystem(res("t_ps2.chd")));
        assertEquals("psx", Downloads.sniffSystem(res("t_psx.chd")));
        assertEquals("saturn", Downloads.sniffSystem(res("t_saturn.chd")));
        assertEquals("", Downloads.sniffSystem(res("t_plain.chd")));
    }
}
