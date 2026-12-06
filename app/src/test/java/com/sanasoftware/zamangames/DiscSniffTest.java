package com.sanasoftware.zamangames;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import org.junit.Test;

/** Real files: CHDs written by chdman 0.289 (every codec chdman can pick), plus ISO, raw BIN/CUE, CSO and ZSO built from the same small discs. */
public class DiscSniffTest {
    private static File res(String name) throws Exception {
        File dir = Files.createTempDirectory("zgd").toFile(); dir.deleteOnExit();
        File f = new File(dir, name);
        try (InputStream in = DiscSniffTest.class.getResourceAsStream("/" + name)) { if (in == null) throw new IllegalStateException("missing " + name); Files.copy(in, f.toPath()); }
        f.deleteOnExit();
        return f;
    }
    private static void is(String expect, String name) throws Exception { assertEquals(name, expect, Downloads.sniffSystem(res(name))); }

    @Test public void dvdChdEveryCodec() throws Exception {
        is("psp", "d_psp_def.chd");     // chdman default: lzma, zlib, huff, flac mixed per hunk
        is("psp", "d_psp_zlib.chd"); is("psp", "d_psp_lzma.chd"); is("psp", "d_psp_huff.chd");
        is("psp", "d_psp_zstd.chd"); is("psp", "d_psp_flac.chd"); is("psp", "d_psp_none.chd");
        is("psp", "d_pspn_zlib.chd");   // no "PSP GAME" label: found by the PSP_GAME folder
        is("ps2", "d_ps2_def.chd"); is("ps2", "d_ps2_zstd.chd");
        is("ps3", "d_ps3_lzma.chd"); is("gc", "d_gc_zlib.chd"); is("wii", "d_wii_def.chd");
    }
    @Test public void cdChdEveryCodec() throws Exception {
        is("psp", "c_psp_def.chd"); is("psp", "c_psp_zs.chd");
        is("ps2", "c_ps2_lz.chd"); is("ps2", "c_ps2_fl.chd"); is("psx", "c_ps1_zl.chd");
    }
    @Test public void unknownDiscStaysUnknown() throws Exception { is("", "d_data_def.chd"); is("", "c_data_def.chd"); is("", "data.iso"); }
    @Test public void isoFiles() throws Exception { is("psp", "psp.iso"); is("ps2", "ps2.iso"); is("ps3", "ps3.iso"); }
    @Test public void rawBinAndCue() throws Exception {
        is("psx", "ps1_raw.bin");
        File dir = Files.createTempDirectory("zgc").toFile(); dir.deleteOnExit();
        for (String n : new String[]{"ps1_raw.bin", "ps1_raw.cue"}) { try (InputStream in = DiscSniffTest.class.getResourceAsStream("/" + n)) { Files.copy(in, new File(dir, n).toPath()); } new File(dir, n).deleteOnExit(); }
        assertEquals("psx", Downloads.sniffSystem(new File(dir, "ps1_raw.cue")));
    }
    @Test public void compressedIso() throws Exception { is("psp", "psp.cso"); is("ps2", "ps2.cso"); is("psp", "psp.zso"); }
    @Test public void infoCarriesKindAndDiscSize() throws Exception {
        org.json.JSONObject o = Downloads.sniffInfo(res("d_data_def.chd"));
        assertEquals("dvd", o.getString("kind")); assertEquals(true, o.getLong("lsize") > 100000);
        assertEquals("cd", Downloads.sniffInfo(res("c_data_def.chd")).getString("kind"));
    }
}
