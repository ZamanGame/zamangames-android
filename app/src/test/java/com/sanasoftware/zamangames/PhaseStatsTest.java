package com.sanasoftware.zamangames;
import org.junit.Test;
import static org.junit.Assert.*;
public class PhaseStatsTest {
 @Test public void waiting() { assertTrue(PhaseStats.display("").contains("مستني")); }
 @Test public void totalsPerRun() {
 String t=PhaseStats.display("[zaman] phase_v1 wall_us=5000000 runs=100 ee_vu_us=1000000 gs_us=2000000 wait_us=1500000 present=90 dirty=80 vblank=99");
 assertTrue(t.contains("10.0")); assertTrue(t.contains("20.0")); assertTrue(t.contains("15.0")); assertTrue(t.contains("run 100")); assertTrue(t.contains("عرض 90"));
 }
}
