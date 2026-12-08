package com.sanasoftware.zamangames;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Frame pacing numbers the core reports. Two views of the same session:
 * the rolling window (p50/p95/p99 of the interval between emulated frames, and the share of frames that
 * missed 1.5x the median), and a timeline of 10-second buckets so the first minute (warm-up: JIT, shader
 * compile, first load) is read separately from the steady state. Measurement only, nothing is changed here.
 */
final class FrameStats {
    /** Buckets 0..5 are the first 60 seconds: the warm-up. Everything after that is the steady state. */
    static final int WARM_BUCKETS = 6;
    private static final Pattern F = Pattern.compile("(ftime_n|ftime_p50_us|ftime_p95_us|ftime_p99_us|ftime_max_us|jank_pct)=(-?\\d+)");
    private static final Pattern B = Pattern.compile("b(\\d+) n=(\\d+) o20=(\\d+) o33=(\\d+) sum_us=(\\d+) max_us=(\\d+)");

    final int n, p50Us, p95Us, p99Us, maxUs, jankPct;
    final int warmFrames, steadyFrames, warmOver20, steadyOver20, jankBuckets, buckets;
    final double warmMeanMs, steadyMeanMs;
    final String timeline;

    private FrameStats(int n, int p50Us, int p95Us, int p99Us, int maxUs, int jankPct,
                       int warmFrames, int warmOver20, long warmUs, int steadyFrames, int steadyOver20, long steadyUs,
                       int jankBuckets, int buckets, String timeline) {
        this.n = n; this.p50Us = p50Us; this.p95Us = p95Us; this.p99Us = p99Us; this.maxUs = maxUs; this.jankPct = jankPct;
        this.warmFrames = warmFrames; this.warmOver20 = warmOver20;
        this.steadyFrames = steadyFrames; this.steadyOver20 = steadyOver20;
        this.warmMeanMs = warmFrames == 0 ? 0 : Math.round(warmUs / 100.0 / warmFrames) / 10.0;
        this.steadyMeanMs = steadyFrames == 0 ? 0 : Math.round(steadyUs / 100.0 / steadyFrames) / 10.0;
        this.jankBuckets = jankBuckets; this.buckets = buckets; this.timeline = timeline == null ? "" : timeline;
    }

    static int pctOf(int count, int part) { return count <= 0 ? 0 : Math.round(100f * part / count); }

    /** Empty stats (no pacing numbers yet) so a report can still be built. */
    static FrameStats empty() { return new FrameStats(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, ""); }

    static FrameStats parse(String timingStats, String timeline) {
        int n = 0, p50 = 0, p95 = 0, p99 = 0, max = 0, jank = 0;
        if (timingStats != null) {
            Matcher m = F.matcher(timingStats);
            while (m.find()) {
                int v = Integer.parseInt(m.group(2));
                switch (m.group(1)) {
                    case "ftime_n": n = v; break;
                    case "ftime_p50_us": p50 = v; break;
                    case "ftime_p95_us": p95 = v; break;
                    case "ftime_p99_us": p99 = v; break;
                    case "ftime_max_us": max = v; break;
                    case "jank_pct": jank = v; break;
                }
            }
        }
        int warmN = 0, warmOver = 0, steadyN = 0, steadyOver = 0, jankBuckets = 0, buckets = 0;
        long warmUs = 0, steadyUs = 0;
        if (timeline != null && !timeline.isEmpty()) {
            for (String part : timeline.split(";")) {
                Matcher m = B.matcher(part);
                if (!m.find()) continue;
                int idx = Integer.parseInt(m.group(1));
                int count = Integer.parseInt(m.group(2));
                int over20 = Integer.parseInt(m.group(3));
                long sum = Long.parseLong(m.group(5));
                buckets++;
                if (count <= 0) continue;
                if (idx < WARM_BUCKETS) { warmN += count; warmOver += over20; warmUs += sum; }
                else { steadyN += count; steadyOver += over20; steadyUs += sum; }
                if (over20 * 10 > count) jankBuckets++;      // more than 10% of the frames in that 10 s missed 20 ms
            }
        }
        return new FrameStats(n, p50, p95, p99, max, jank, warmN, warmOver, warmUs, steadyN, steadyOver, steadyUs,
                jankBuckets, buckets, timeline);
    }

    /** One line for the log: warm-up and steady state side by side, so a slow first minute is not read as slow play. */
    String summary() {
        if (n == 0 && buckets == 0) return "";
        return String.format(Locale.US,
                "frames n=%d p50=%.1fms p95=%.1fms p99=%.1fms max=%.1fms jank=%d%% warm=%d/%d%%/%.1fms steady=%d/%d%%/%.1fms jank_buckets=%d/%d",
                n, p50Us / 1000.0, p95Us / 1000.0, p99Us / 1000.0, maxUs / 1000.0, jankPct,
                warmFrames, pctOf(warmFrames, warmOver20), warmMeanMs,
                steadyFrames, pctOf(steadyFrames, steadyOver20), steadyMeanMs, jankBuckets, buckets);
    }
}
