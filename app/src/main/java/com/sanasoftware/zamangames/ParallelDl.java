package com.sanasoftware.zamangames;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicLongArray;

/**
 * Downloads one file over several HTTPS connections at once (HTTP Range), because a single connection to GitHub's CDN is often slow on some phones/networks.
 * Progress is kept in a small state file, so a dropped connection resumes each part where it stopped. Falls back (returns -1) when the server does not do ranges.
 * The caller checks the SHA-256 of the finished file.
 */
final class ParallelDl {
    private ParallelDl() { }
    interface Progress { void on(long done, long total); }

    private static final int BUF = 1 << 18;

    /** The host does not resolve: the phone is offline or DNS is dead. Retrying a DNS failure 5 times per part x 4 parts x 6 passes is pointless. */
    static final class Offline extends IOException { Offline(String m) { super(m); } }

    /** Result of probing: final URL after redirects and the total size; null when ranges are not supported. */
    private static final class Probe { String url; long total; }

    private static HttpURLConnection open(String url, long from, long to) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(false); c.setConnectTimeout(15000); c.setReadTimeout(20000);
        c.setRequestProperty("Accept-Encoding", "identity"); c.setRequestProperty("User-Agent", "ZamanGames-Android");
        c.setRequestProperty("Range", "bytes=" + from + "-" + to);
        return c;
    }

    private static Probe probe(String url) throws IOException {
        String cur = url;
        for (int i = 0; i < 6; i++) {
            if (!cur.startsWith("https://")) throw new IOException("scheme");
            HttpURLConnection c = open(cur, 0, 0);
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) { String loc = c.getHeaderField("Location"); c.disconnect(); if (loc == null) throw new IOException("redirect"); cur = new URL(new URL(cur), loc).toString(); continue; }
            String cr = c.getHeaderField("Content-Range"); c.disconnect();
            if (code != 206 || cr == null || !cr.contains("/")) return null;
            Probe p = new Probe(); p.url = cur;
            try { p.total = Long.parseLong(cr.substring(cr.indexOf('/') + 1).trim()); } catch (Exception e) { return null; }
            return p;
        }
        throw new IOException("redirects");
    }

    /** Returns the file size when the whole file is now in {@code part}; -1 when parallel download does not apply (nothing was written). Throws IOException when it must be retried. */
    static long fetch(final String url, final File part, File stateFile, final int parts, final Progress progress) throws IOException {
        final Probe pr;
        try { pr = probe(url); } catch (java.net.UnknownHostException uhe) { throw new Offline(String.valueOf(uhe.getMessage())); }
        if (pr == null || pr.total < 4_000_000L) return -1;
        final long total = pr.total;
        final long chunk = (total + parts - 1) / parts;
        final AtomicLongArray pos = new AtomicLongArray(parts);
        boolean resumed = false;
        try {
            String[] l = new String(java.nio.file.Files.readAllBytes(stateFile.toPath()), StandardCharsets.UTF_8).trim().split("\\s+");
            if (l.length == parts + 1 && Long.parseLong(l[0]) == total && part.length() == total) {
                for (int i = 0; i < parts; i++) { long v = Long.parseLong(l[i + 1]); long s = i * chunk, e = Math.min(total, (i + 1) * chunk); pos.set(i, Math.max(s, Math.min(e, v))); }
                resumed = true;
            }
        } catch (Exception ignored) { }
        if (!resumed) {
            part.delete();
            try (RandomAccessFile f = new RandomAccessFile(part, "rw")) { f.setLength(total); }
            for (int i = 0; i < parts; i++) pos.set(i, i * chunk);
        }
        final String[] cur = { pr.url };
        final IOException[] fail = { null };
        final boolean[] offline = { false };
        Thread[] th = new Thread[parts];
        for (int i = 0; i < parts; i++) {
            final int idx = i; final long end = Math.min(total, (i + 1) * chunk);
            th[i] = new Thread(() -> {
                try (RandomAccessFile f = new RandomAccessFile(part, "rw")) {
                    byte[] buf = new byte[BUF]; int attempt = 0;
                    while (pos.get(idx) < end) {
                        if (offline[0]) return;
                        try {
                            HttpURLConnection c = open(cur[0], pos.get(idx), end - 1);
                            int code = c.getResponseCode();
                            if (code != 206) { c.disconnect(); if (code == 401 || code == 403 || code == 404 || code == 410) { Probe np = probe(url); if (np != null && np.total == total) cur[0] = np.url; } throw new IOException("http_" + code); }
                            try (InputStream in = c.getInputStream()) {
                                int n;
                                while (pos.get(idx) < end && (n = in.read(buf, 0, (int) Math.min(buf.length, end - pos.get(idx)))) > 0) {
                                    f.seek(pos.get(idx)); f.write(buf, 0, n); pos.addAndGet(idx, n);
                                }
                            } finally { c.disconnect(); }
                            attempt = 0;
                            if (pos.get(idx) < end) throw new IOException("short");
                        } catch (IOException e) {
                            if (e instanceof java.net.UnknownHostException) { offline[0] = true; synchronized (fail) { if (fail[0] == null) fail[0] = e; } return; }
                            if (++attempt > 5) { synchronized (fail) { if (fail[0] == null) fail[0] = e; } return; }
                            ZgLog.w("update", "part " + idx + " retry " + attempt + ": " + e.getClass().getSimpleName() + " " + e.getMessage());
                            try { Thread.sleep(Math.min(20000L, 1500L * (1L << (attempt - 1)))); } catch (InterruptedException ie) { return; }
                        }
                    }
                } catch (IOException e) { synchronized (fail) { if (fail[0] == null) fail[0] = e; } }
            }, "zg-dl-" + i);
            th[i].setDaemon(true); th[i].start();
        }
        long lastSave = 0;
        while (true) {
            boolean alive = false; for (Thread t : th) if (t.isAlive()) alive = true;
            long done = 0; StringBuilder st = new StringBuilder().append(total);
            for (int i = 0; i < parts; i++) { done += pos.get(i) - i * chunk; st.append(' ').append(pos.get(i)); }
            progress.on(done, total);
            long now = System.currentTimeMillis();
            if (now - lastSave > 1500 || !alive) { lastSave = now; try { java.nio.file.Files.write(stateFile.toPath(), st.toString().getBytes(StandardCharsets.UTF_8)); } catch (Exception ignored) { } }
            if (!alive) break;
            try { Thread.sleep(300); } catch (InterruptedException e) { throw new IOException("interrupted"); }
        }
        synchronized (fail) { if (fail[0] != null) throw (offline[0] ? new Offline(String.valueOf(fail[0].getMessage())) : fail[0]); }
        for (int i = 0; i < parts; i++) if (pos.get(i) < Math.min(total, (i + 1) * chunk)) throw new IOException("incomplete");
        stateFile.delete();
        return total;
    }
}
