package com.sanasoftware.zamangames;

/**
 * Picks the default graphics level from what the phone actually is.
 *
 * The old rule looked at RAM and core count only, so a phone with plenty of RAM but a weak GPU
 * (Samsung SM-A155F: 7.7 GB, 8 cores, Mali-G57 MC2) was given "high" - the heaviest internal
 * resolution - while a strong GPU with 6 GB was given "balanced". For an emulator the GPU is the
 * part that decides whether the higher levels are usable, so it has to be part of the decision.
 *
 * This class is pure on purpose: no Android imports, so the rules can be tested on the build
 * machine against real device profiles instead of guessed at on a phone.
 */
final class DeviceTier {

    private DeviceTier() { }

    /** level: "low", "balanced" or "high". reason: short, for the device log line. */
    static final class Tier {
        final String level;
        final String reason;

        Tier(String level, String reason) {
            this.level = level;
            this.reason = reason;
        }

        @Override public String toString() { return level + " (" + reason + ")"; }
    }

    static final String LOW = "low";
    static final String BALANCED = "balanced";
    static final String HIGH = "high";

    /** GPU classes, weakest first. UNKNOWN never upgrades a device: an unrecognised GPU is treated as mid. */
    static final int GPU_UNKNOWN = 0;
    static final int GPU_WEAK = 1;
    static final int GPU_MID = 2;
    static final int GPU_STRONG = 3;

    /**
     * Classifies a GL renderer string ("Mali-G57 MC2", "Adreno (TM) 750", "Xclipse 940", ...).
     * Anything it does not recognise comes back as GPU_UNKNOWN so the caller stays conservative.
     */
    static int gpuClass(String gpu) {
        if (gpu == null) return GPU_UNKNOWN;
        String s = gpu.toLowerCase().trim();
        if (s.isEmpty()) return GPU_UNKNOWN;

        if (s.contains("adreno")) {
            int n = firstNumber(s, "adreno");
            if (n <= 0) return GPU_UNKNOWN;
            if (n >= 700) return GPU_STRONG;
            if (n >= 660) return GPU_MID;
            return GPU_WEAK;
        }
        if (s.contains("xclipse")) return GPU_STRONG;          // AMD RDNA in Exynos
        if (s.contains("mali")) {
            int series = maliSeries(s);                        // G57 -> 57, G710 -> 710
            int mc = maliCores(s);                             // MC2 -> 2, MC14 -> 14, 0 when absent
            if (series <= 0) return GPU_UNKNOWN;
            if (series >= 700) return mc >= 10 ? GPU_STRONG : GPU_MID;
            if (series >= 76) return mc >= 10 ? GPU_STRONG : GPU_MID;   // G76/G77/G78
            if (series >= 70) return GPU_MID;                            // G71/G72
            if (series >= 50) return GPU_WEAK;                           // G51/G52/G57
            return GPU_WEAK;                                             // G31/G35/G25
        }
        if (s.contains("powervr")) {
            // Rogue GE83xx in the cheap chipsets; the newer DXT/GT7 parts are not used in phones.
            return GPU_WEAK;
        }
        return GPU_UNKNOWN;
    }

    /**
     * The decision. Order matters: a low-RAM device is "low" no matter what the GPU says, and a GPU
     * we cannot name never earns "high".
     */
    static Tier pick(String socModel, String hardware, String gpu, double ramGb, int cores, boolean lowRam) {
        String soc = socModel == null ? "" : socModel.trim();

        if (lowRam) return new Tier(LOW, "low-ram-device");
        if (ramGb < 3.0) return new Tier(LOW, "ram<3");
        if (cores > 0 && cores <= 4 && ramGb < 6.0) return new Tier(LOW, "cores<=4 ram<6");

        int g = gpuClass(gpu);
        String gpuName = (gpu == null || gpu.trim().isEmpty()) ? "unknown-gpu" : gpu.trim();

        switch (g) {
            case GPU_STRONG:
                if (ramGb >= 6.0 && cores >= 8) return new Tier(HIGH, gpuName + "+ram>=6+cores>=8");
                return new Tier(BALANCED, gpuName + "+small");
            case GPU_MID:
                if (ramGb >= 8.0 && cores >= 8) return new Tier(HIGH, gpuName + "+ram>=8+cores>=8");
                return new Tier(BALANCED, gpuName);
            case GPU_WEAK:
                // A weak GPU can still carry "balanced" when the rest of the phone is big enough,
                // but never "high": that is the mistake the old rule made.
                if (ramGb >= 6.0 && cores >= 8) return new Tier(BALANCED, gpuName + "+big-ram");
                return new Tier(LOW, gpuName + "+small");
            default:
                if (!soc.isEmpty() && ramGb >= 8.0 && cores >= 8) return new Tier(BALANCED, "unknown-gpu soc=" + soc);
                return new Tier(BALANCED, "unknown-gpu");
        }
    }

    /** First integer that appears after the given word, or -1. */
    private static int firstNumber(String s, String after) {
        int i = s.indexOf(after);
        if (i < 0) return -1;
        int j = i + after.length();
        while (j < s.length() && !Character.isDigit(s.charAt(j))) j++;
        int k = j;
        while (k < s.length() && Character.isDigit(s.charAt(k))) k++;
        if (k == j) return -1;
        try { return Integer.parseInt(s.substring(j, k)); } catch (Exception e) { return -1; }
    }

    /** "mali-g57 mc2" -> 57, "mali-g710" -> 710, "mali-t880" -> -1 (not a G-series part). */
    private static int maliSeries(String s) {
        int i = s.indexOf("g");
        if (i < 0) return -1;
        int j = i + 1;
        int k = j;
        while (k < s.length() && Character.isDigit(s.charAt(k))) k++;
        if (k == j) return -1;
        try { return Integer.parseInt(s.substring(j, k)); } catch (Exception e) { return -1; }
    }

    /** "mc2" -> 2, missing -> 0. */
    private static int maliCores(String s) {
        int i = s.indexOf("mc");
        if (i < 0) return 0;
        int j = i + 2;
        int k = j;
        while (k < s.length() && Character.isDigit(s.charAt(k))) k++;
        if (k == j) return 0;
        try { return Integer.parseInt(s.substring(j, k)); } catch (Exception e) { return 0; }
    }
}
