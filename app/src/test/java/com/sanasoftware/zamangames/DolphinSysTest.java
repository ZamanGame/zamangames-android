package com.sanasoftware.zamangames;

import static org.junit.Assert.*;
import org.junit.Test;

public class DolphinSysTest {
    @Test public void takesSettingsAndData() {
        assertEquals("GameSettings/GALE01.ini", DolphinSys.accept("dolphin-emu/Sys/GameSettings/GALE01.ini"));
        assertEquals("totaldb.dsy", DolphinSys.accept("dolphin-emu/Sys/totaldb.dsy"));
        assertEquals("GC/font_western.bin", DolphinSys.accept("dolphin-emu/Sys/GC/font_western.bin"));
    }
    @Test public void neverTakesFirmwareOrGames() {
        assertNull(DolphinSys.accept("dolphin-emu/Sys/GC/USA/IPL.bin"));
        assertNull(DolphinSys.accept("dolphin-emu/Sys/GC/bios.bin"));
        assertNull(DolphinSys.accept("dolphin-emu/Sys/game.iso"));
        assertNull(DolphinSys.accept("dolphin-emu/Sys/title.wad"));
    }
    @Test public void dspSkippedWhileFlagIsOn() {
        assertTrue(DolphinSys.SKIP_DSP);
        assertNull(DolphinSys.accept("dolphin-emu/Sys/GC/dsp_rom.bin"));
        assertNull(DolphinSys.accept("dolphin-emu/Sys/GC/dsp_coef.bin"));
    }
    @Test public void rejectsOddPaths() {
        assertNull(DolphinSys.accept("dolphin-emu/Sys/../evil"));
        assertNull(DolphinSys.accept("other/Sys/a.ini"));
        assertNull(DolphinSys.accept("dolphin-emu/Sys/Dir/"));
        assertNull(DolphinSys.accept(null));
    }
}
