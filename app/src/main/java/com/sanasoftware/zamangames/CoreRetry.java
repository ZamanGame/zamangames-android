package com.sanasoftware.zamangames;

/**
 * Retry policy for core downloads, kept pure so the rule "retry quietly, report only a real failure" is testable.
 *
 * A dropped line or a failed DNS lookup that succeeds on the next attempt is normal on a phone; it must not read
 * as a failure in the log or in the diagnostics feed. Only the last attempt prints the exception detail, and only
 * an exhausted retry loop counts as a failure.
 */
public final class CoreRetry {
    private CoreRetry() { }

    /** Waits between attempts, in ms. The last entry is the wait before the final attempt. */
    static final long[] BACKOFF_MS = {1000L, 3000L, 6000L};

    /** Attempts in total: one more than the waits. */
    public static int attempts() { return BACKOFF_MS.length + 1; }

    /** Wait before attempt `next` (0-based), 0 for the first attempt. */
    public static long waitMs(int next) { return next > 0 && next < attempts() ? BACKOFF_MS[next - 1] : 0L; }

    /** True only for the final attempt: the attempt that decides whether this was a real failure. */
    public static boolean logDetail(int attemptZeroBased) { return attemptZeroBased >= attempts() - 1; }

    /** Results that are worth another attempt. "ok" and "same" are done; "play" and "skip" are not ours to retry. */
    public static boolean retryable(String r) {
        return "error".equals(r) || "timeout".equals(r) || "nofile".equals(r) || "size".equals(r)
                || "sha".equals(r) || "elf".equals(r) || "move".equals(r);
    }
}
