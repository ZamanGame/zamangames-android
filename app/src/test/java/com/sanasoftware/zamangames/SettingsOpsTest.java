package com.sanasoftware.zamangames;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.File;
import java.util.*;

public class SettingsOpsTest {
  @Test public void journalSurvivesAndDetectsLoss() throws Exception {
    File f = File.createTempFile("journal", ".txt");
    try {
      Map<String,String> saved = new TreeMap<>();
      saved.put("gq_abc", "low"); saved.put("padmap_ps2", "96=100;97=99"); saved.put("noprof_abc", "true");
      SettingsOps.writeJournal(f, saved);
      assertEquals(0, SettingsOps.mismatches(f, new TreeMap<>(saved)));
      Map<String,String> lost = new TreeMap<>(saved); lost.remove("gq_abc");
      assertEquals(1, SettingsOps.mismatches(f, lost));
      Map<String,String> changed = new TreeMap<>(saved); changed.put("noprof_abc", "false");
      assertEquals(1, SettingsOps.mismatches(f, changed));
    } finally { f.delete(); }
  }
  @Test public void trackedKeysAreOnlySettings() {
    assertTrue(SettingsOps.tracked("gq_1a2b")); assertTrue(SettingsOps.tracked("padmap_ps2"));
    assertFalse(SettingsOps.tracked("g_email")); assertFalse(SettingsOps.tracked("recent")); assertFalse(SettingsOps.tracked("quality"));
  }
}
