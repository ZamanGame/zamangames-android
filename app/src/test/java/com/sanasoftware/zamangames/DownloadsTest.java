package com.sanasoftware.zamangames;

import static org.junit.Assert.*;
import org.junit.Test;

public class DownloadsTest {
    @Test public void systemFromExtension() {
        assertEquals("snes", Downloads.systemForName("Game.SFC"));
        assertEquals("nes", Downloads.systemForName("a.b.nes"));
        assertEquals("", Downloads.systemForName("disc.iso"));
        assertEquals("", Downloads.systemForName("noext"));
    }
    @Test public void safeNames() {
        assertEquals("a.nes", Downloads.safeName("../../a.nes"));
        assertEquals("a_b.nes", Downloads.safeName("a:b.nes"));
        assertEquals("x.nes", Downloads.safeName(".hidden/.x.nes"));
        assertTrue(Downloads.safeName(new String(new char[300]).replace('\0', 'a') + ".gba").endsWith(".gba"));
    }
    @Test public void nameFromUrl() {
        assertEquals("My Game.gba", Downloads.nameFromUrl("https://x.test/a/My%20Game.gba?token=1"));
        assertEquals("", Downloads.nameFromUrl("https://x.test/"));
    }
    @Test public void dispositionHeader() {
        assertEquals("a b.nes", Downloads.nameFromDisposition("attachment; filename=\"a b.nes\""));
        assertEquals("é.nes", Downloads.nameFromDisposition("attachment; filename*=UTF-8''%C3%A9.nes"));
        assertEquals("", Downloads.nameFromDisposition(null));
    }
    @Test public void onlyHttp() {
        assertTrue(Downloads.isHttp(" https://a.test/x"));
        assertTrue(Downloads.isHttp("http://a.test/x"));
        assertFalse(Downloads.isHttp("file:///sdcard/x"));
        assertFalse(Downloads.isHttp("javascript:alert(1)"));
        assertFalse(Downloads.isHttp(null));
    }
    @Test public void everySystemHasAFolder() {
        for (String s : Downloads.EXT.values()) assertTrue(s, Downloads.DIR.containsKey(s));
    }
    @Test public void unzipsTheRightRom() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("zgz").toFile();
        java.io.File zip = new java.io.File(dir, "a.zip");
        try (java.util.zip.ZipOutputStream o = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(zip))) {
            o.putNextEntry(new java.util.zip.ZipEntry("README.md")); o.write(1); o.closeEntry();
            o.putNextEntry(new java.util.zip.ZipEntry("../evil/game.gba")); o.write(new byte[]{1, 2, 3}); o.closeEntry();
        }
        java.io.File out = Downloads.extractRom(zip, dir, "gba");
        assertNotNull(out); assertEquals("game.gba", out.getName()); assertEquals(dir, out.getParentFile());
        assertNull(Downloads.extractRom(zip, dir, "nes"));
    }
    @Test public void zipFromBrowserIsSortedByItsRom() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("zgb").toFile();
        java.io.File one = new java.io.File(dir, "one.zip"), mixed = new java.io.File(dir, "mixed.zip"), none = new java.io.File(dir, "none.zip");
        try (java.util.zip.ZipOutputStream o = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(one))) {
            o.putNextEntry(new java.util.zip.ZipEntry("info.txt")); o.write(1); o.closeEntry();
            o.putNextEntry(new java.util.zip.ZipEntry("Game (USA).sfc")); o.write(new byte[]{1}); o.closeEntry();
        }
        try (java.util.zip.ZipOutputStream o = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(mixed))) {
            o.putNextEntry(new java.util.zip.ZipEntry("a.nes")); o.write(1); o.closeEntry();
            o.putNextEntry(new java.util.zip.ZipEntry("b.gba")); o.write(1); o.closeEntry();
        }
        try (java.util.zip.ZipOutputStream o = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(none))) {
            o.putNextEntry(new java.util.zip.ZipEntry("readme.txt")); o.write(1); o.closeEntry();
        }
        assertEquals("snes", Downloads.systemForZip(one));
        assertEquals("", Downloads.systemForZip(mixed));
        assertEquals("", Downloads.systemForZip(none));
        assertEquals("", Downloads.systemForZip(new java.io.File(dir, "missing.zip")));
        java.io.File out = Downloads.extractRom(one, dir, "snes");
        assertNotNull(out); assertEquals("Game (USA).sfc", out.getName());
    }
    @Test public void sharedDiscExtensions() {
        assertTrue(Downloads.isSharedDiscExt("Tekken 3.CHD")); assertTrue(Downloads.isSharedDiscExt("a.iso")); assertTrue(Downloads.isSharedDiscExt("a.cue"));
        assertFalse(Downloads.isSharedDiscExt("a.nes")); assertFalse(Downloads.isSharedDiscExt("a.zip")); assertFalse(Downloads.isSharedDiscExt("notes.txt"));
    }
}
