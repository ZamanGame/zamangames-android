package com.sanasoftware.zamangames;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** The pacing numbers have to keep the warm-up (first 60 s) apart from the steady state, or a slow first minute reads as slow play. */
public class FrameStatsTest {

    private static final String WINDOW = "timing_total run_us=100 render_us=2 ftime_n=600 ftime_p50_us=16666 ftime_p95_us=22000 "
            + "ftime_p99_us=33000 ftime_max_us=41000 jank_pct=7";

    @Test public void windowPercentilesAreRead() {
        FrameStats f = FrameStats.parse(WINDOW, "");
        assertEquals(600, f.n);
        assertEquals(16666, f.p50Us);
        assertEquals(33000, f.p99Us);
        assertEquals(7, f.jankPct);
    }

    @Test public void firstMinuteIsCountedApartFromTheRest() {
        String timeline = "b0 n=300 o20=120 o33=40 sum_us=9000000 max_us=90000;"
                + "b5 n=600 o20=60 o33=0 sum_us=10000000 max_us=25000;"
                + "b6 n=600 o20=0 o33=0 sum_us=10010000 max_us=21000;"
                + "b7 n=600 o20=0 o33=0 sum_us=10000000 max_us=18000";
        FrameStats f = FrameStats.parse(WINDOW, timeline);
        assertEquals(900, f.warmFrames);
        assertEquals(180, f.warmOver20);
        assertEquals(20, FrameStats.pctOf(f.warmFrames, f.warmOver20));      // 180 of 900 frames
        assertEquals(1200, f.steadyFrames);
        assertEquals(0, f.steadyOver20);
        assertEquals(0, FrameStats.pctOf(f.steadyFrames, f.steadyOver20));
        assertEquals(16.7, f.steadyMeanMs, 0.1);
        // one warm bucket is over 10% slow, none of the steady buckets is
        assertEquals(1, f.jankBuckets);
        assertEquals(4, f.buckets);
    }

    @Test public void nothingReportedGivesEmptyStats() {
        FrameStats f = FrameStats.parse("", "");
        assertEquals(0, f.n);
        assertEquals(0, f.warmFrames);
        assertEquals("", f.summary());
    }

    @Test public void summaryReadsWarmAndSteady() {
        String s = FrameStats.parse(WINDOW, "b0 n=300 o20=120 o33=0 sum_us=9000000 max_us=90000").summary();
        assertTrue(s, s.contains("warm=300/40%"));   // 120 of 300 frames in that bucket
    }

    @Test public void fpsPercentilesUseTheRealRank() {
        int[] sorted = {9, 20, 30, 40, 42, 55, 60};
        assertEquals(9, Diag.percentile(sorted, 0.01));
        assertEquals(40, Diag.percentile(sorted, 0.50));
        assertEquals(60, Diag.percentile(sorted, 0.95));
        assertEquals(0, Diag.percentile(new int[0], 0.5));
    }
}
