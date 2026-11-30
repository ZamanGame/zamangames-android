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
        assertEquals("psp", Downloads.sniffSystem(tmp(".iso", iso)));
        assertEquals("", Downloads.sniffSystem(tmp(".iso", new byte[100000])));
        byte[] pbp = new byte[0x200];
        pbp[0x25] = 1;   // PSAR offset 0x100
        byte[] m = "PSISOIMG".getBytes();
        System.arraycopy(m, 0, pbp, 0x100, 8);
        assertEquals("psx", Downloads.sniffSystem(tmp(".pbp", pbp)));
        System.arraycopy("NPUMDIMG".getBytes(), 0, pbp, 0x100, 8);
        assertEquals("psp", Downloads.sniffSystem(tmp(".pbp", pbp)));
    }
}
