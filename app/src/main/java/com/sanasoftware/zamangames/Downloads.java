package com.sanasoftware.zamangames;

import java.io.File;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * In-app downloader (m24). Plain HTTP(S) GET with resume (Range) into ZamanGames/<System>.
 * The app ships with no links at all: every URL comes from the user (pasted, or typed into the catalog).
 * Pure Java on purpose, so the file-name and system helpers can be unit-tested.
 */
final class Downloads {
    interface Sink { void emit(String name, String json); }

    /** system id -> folder under ZamanGames (same names as Bridge.SYSTEM_DIRS). */
    static final Map<String, String> DIR = new HashMap<>();
    /** Extensions that point to exactly one system. Shared ones (bin, iso, chd, pbp, cue, zip) are left out on purpose. */
    static final Map<String, String> EXT = new HashMap<>();
    static {
        String[][] d = {{"nes", "NES"}, {"snes", "SNES"}, {"gb", "GB"}, {"gbc", "GBC"}, {"gba", "GBA"}, {"genesis", "Genesis"}, {"mastersystem", "MasterSystem"},
                {"atari", "Atari"}, {"psx", "PS1"}, {"psp", "PSP"}, {"n64", "N64"}, {"nds", "NDS"}, {"dc", "Dreamcast"}};
        for (String[] x : d) DIR.put(x[0], x[1]);
        String[][] e = {{"nes", "nes"}, {"sfc", "snes"}, {"smc", "snes"}, {"gb", "gb"}, {"gbc", "gbc"}, {"gba", "gba"}, {"md", "genesis"}, {"gen", "genesis"}, {"smd", "genesis"},
                {"sms", "mastersystem"}, {"a26", "atari"}, {"n64", "n64"}, {"z64", "n64"}, {"v64", "n64"}, {"nds", "nds"}, {"gdi", "dc"}, {"cdi", "dc"}, {"cso", "psp"}};
        for (String[] x : e) EXT.put(x[0], x[1]);
    }

    static String ext(String name) {
        if (name == null) return "";
        int i = name.lastIndexOf('.');
        return i < 0 ? "" : name.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    /** Disc-image extensions shared by several systems: the system comes from the game the user tapped, not from the file. */
    static boolean isSharedDiscExt(String name) { String x = ext(name); return x.equals("chd") || x.equals("iso") || x.equals("cue") || x.equals("pbp") || x.equals("m3u"); }

    /** Looks inside a disc file for a hard sign of its console: "psp", "psx", "ps2" (too big for PS1/PSP) or "" when it cannot tell. Never guesses from the extension. */
    static String sniffSystem(File f) {
        String x = ext(f.getName());
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            long len = r.length();
            if (x.equals("pbp")) {
                if (len < 0x30) return "";
                byte[] h = new byte[0x28]; r.readFully(h);
                long psar = (h[0x24] & 0xffL) | ((h[0x25] & 0xffL) << 8) | ((h[0x26] & 0xffL) << 16) | ((h[0x27] & 0xffL) << 24);
                if (psar <= 0 || psar + 8 > len) return "psp";
                r.seek(psar); byte[] m = new byte[8]; r.readFully(m);
                String s = new String(m, java.nio.charset.StandardCharsets.ISO_8859_1);
                return (s.startsWith("PSISOIMG") || s.startsWith("PSTITLEI")) ? "psx" : "psp";
            }
            if (x.equals("iso")) {
                byte[] b = new byte[(int) Math.min(len, 2L * 1024 * 1024)]; r.readFully(b);
                byte[] k = "PSP_GAME".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
                for (int i = 0; i + k.length <= b.length; i++) {
                    int j = 0; while (j < k.length && b[i + j] == k[j]) j++;
                    if (j == k.length) return "psp";
                }
                if (len > 800L * 1024 * 1024) return "ps2";
            }
        } catch (Exception ignored) { ZgLog.w("download", "ignored error at line 67", ignored); }
        return "";
    }

    /** "" when the extension does not decide the system. */
    static String systemForName(String name) { String s = EXT.get(ext(name)); return s == null ? "" : s; }

    /** Keeps a file name safe to create: no path parts, no reserved characters, not hidden, max 120 chars. */
    static String safeName(String raw) {
        if (raw == null) return "";
        String n = raw.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1);
        n = n.replaceAll("[\\p{Cntrl}:*?\"<>|]", "_").trim();
        while (n.startsWith(".")) n = n.substring(1);
        if (n.length() > 120) { String x = ext(n); n = n.substring(0, 120 - (x.isEmpty() ? 0 : x.length() + 1)) + (x.isEmpty() ? "" : "." + x); }
        return n;
    }

    static String nameFromUrl(String url) {
        try {
            String p = new URL(url).getPath();
            String last = p.substring(p.lastIndexOf('/') + 1);
            return safeName(java.net.URLDecoder.decode(last.replace("+", "%2B"), "UTF-8"));
        } catch (Exception e) { return ""; }
    }

    /** Reads filename from a Content-Disposition header, or "" . */
    static String nameFromDisposition(String h) {
        if (h == null) return "";
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("filename\\*\\s*=\\s*[^']*'[^']*'([^;]+)", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(h);
            if (m.find()) return safeName(java.net.URLDecoder.decode(m.group(1).trim().replace("+", "%2B"), "UTF-8"));
            m = java.util.regex.Pattern.compile("filename\\s*=\\s*\"?([^\";]+)\"?", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(h);
            if (m.find()) return safeName(m.group(1).trim());
        } catch (Exception ignored) { ZgLog.w("download", "ignored error at line 101", ignored); }
        return "";
    }

    static File uniqueFile(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        String x = ext(name);
        String base = x.isEmpty() ? name : name.substring(0, name.length() - x.length() - 1);
        for (int i = 2; i < 1000; i++) {
            f = new File(dir, base + " (" + i + ")" + (x.isEmpty() ? "" : "." + x));
            if (!f.exists()) return f;
        }
        return f;
    }

    /** The one system whose game files sit inside this zip, or "" when none or several. Used to sort a zip from the browser. */
    static String systemForZip(File zip) {
        String found = "";
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(zip)) {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> en = z.entries();
            int seen = 0;
            while (en.hasMoreElements() && seen++ < 500) {
                java.util.zip.ZipEntry e = en.nextElement();
                if (e.isDirectory()) continue;
                String sys = systemForName(e.getName());
                if (sys.isEmpty()) continue;
                if (found.isEmpty()) found = sys; else if (!found.equals(sys)) return "";
            }
        } catch (Exception ignored) { return ""; }
        return found;
    }

    /** Takes the first game file of this system out of a zip (flat name, no folders, max 256 MB). null when there is none. */
    static File extractRom(File zip, File dir, String sys) {
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(zip)) {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                java.util.zip.ZipEntry e = en.nextElement();
                if (e.isDirectory()) continue;
                String n = safeName(e.getName());
                boolean ok = sys.equals(systemForName(n)) || (!n.isEmpty() && "bin".equals(ext(n)) && ("genesis".equals(sys) || "atari".equals(sys)));
                if (!ok || e.getSize() > 268435456L) continue;
                File out = uniqueFile(dir, n);
                try (InputStream in = z.getInputStream(e); java.io.FileOutputStream o = new java.io.FileOutputStream(out)) {
                    byte[] b = new byte[1 << 16]; int r; while ((r = in.read(b)) > 0) o.write(b, 0, r);
                }
                return out;
            }
        } catch (Exception ignored) { ZgLog.w("download", "ignored error at line 150", ignored); }
        return null;
    }

    /** Plain http links are upgraded to https: the app no longer allows cleartext traffic. */
    static String secure(String url) {
        String u = url == null ? "" : url.trim();
        if (!u.regionMatches(true, 0, "http://", 0, 7)) return u;
        String host = u.substring(7).split("[/:?#]", 2)[0].toLowerCase(java.util.Locale.ROOT);
        if (host.equals("localhost") || host.equals("127.0.0.1")) return u;   // local test servers only
        return "https://" + u.substring(7);
    }

    static boolean isHttp(String url) {
        if (url == null) return false;
        String u = url.trim().toLowerCase(Locale.ROOT);
        return u.startsWith("http://") || u.startsWith("https://");
    }

    // ---------------------------------------------------------------- the downloader

    private final File root;
    private final Sink sink;
    private final ConcurrentHashMap<String, AtomicBoolean> cancels = new ConcurrentHashMap<>();
    private final java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);

    Downloads(File root, Sink sink) { this.root = root; this.sink = sink; }

    void cancel(String id) { AtomicBoolean c = cancels.get(id); if (c != null) c.set(true); }

    void start(final String id, final String url, final String system, final String wantedName) {
        final AtomicBoolean cancel = new AtomicBoolean(false);
        cancels.put(id, cancel);
        pool.execute(() -> {
            try { run(id, url.trim(), system, wantedName, cancel); }
            catch (Exception e) { try { ZgLog.w("download", "failed", e); } catch (Throwable ignored) { } event(id, "error", "{\"code\":\"" + (e instanceof java.io.IOException ? "network" : "failed") + "\"}"); }
            finally { cancels.remove(id); }
        });
    }

    private void event(String id, String state, String extra) {
        String body = extra == null ? "" : extra;
        if (body.startsWith("{")) body = "," + body.substring(1, body.length() - 1);
        else body = "";
        sink.emit("dl", "{\"id\":\"" + id + "\",\"state\":\"" + state + "\"" + body + "}");
    }

    private HttpURLConnection open(String url, long from) throws java.io.IOException {
        String cur = secure(url);
        for (int i = 0; i < 6; i++) {
            cur = secure(cur);
            if (!isHttp(cur)) throw new java.io.IOException("bad_scheme");
            URL u = new URL(cur);
            HttpURLConnection c = (HttpURLConnection) u.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000); c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", "ZamanGames-Android");
            c.setRequestProperty("Accept-Encoding", "identity");
            if (from > 0) c.setRequestProperty("Range", "bytes=" + from + "-");
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = c.getHeaderField("Location"); c.disconnect();
                if (loc == null) throw new java.io.IOException("redirect");
                cur = new URL(u, loc).toString();
                continue;
            }
            return c;
        }
        throw new java.io.IOException("redirects");
    }

    static String q(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : (s == null ? "" : s).toCharArray()) {
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
            else b.append(c);
        }
        return b.append('"').toString();
    }

    void runSync(String id, String url, String system, String wantedName) throws Exception { run(id, url.trim(), system, wantedName, new AtomicBoolean(false)); }

    private void run(String id, String url, String system, String wantedName, AtomicBoolean cancel) throws Exception {
        if (!isHttp(url)) { event(id, "error", "{\"code\":\"bad_link\"}"); return; }
        File partDir = new File(root, ".partial");
        partDir.mkdirs();
        String key = Integer.toHexString(url.hashCode());
        File part = new File(partDir, key + ".part");
        long have = part.exists() ? part.length() : 0;
        event(id, "start", "{\"name\":" + q(wantedName == null ? "" : wantedName) + ",\"resume\":" + (have > 0) + "}");
        HttpURLConnection c = open(url, have);
        int code = c.getResponseCode();
        if (code == 416 && have > 0) { c.disconnect(); c = open(url, 0); code = c.getResponseCode(); have = 0; part.delete(); }
        if (code != 200 && code != 206) { c.disconnect(); event(id, "error", "{\"code\":\"http_" + code + "\"}"); return; }
        boolean resumed = code == 206 && have > 0;
        if (!resumed) { have = 0; part.delete(); }
        // name: server header, then the link, then what the catalog said
        String name = nameFromDisposition(c.getHeaderField("Content-Disposition"));
        if (name.isEmpty()) { String fromLink = nameFromUrl(url); if (!ext(fromLink).isEmpty()) name = fromLink; }
        if (name.isEmpty()) name = nameFromUrl(c.getURL().toString());
        if (name.isEmpty() && wantedName != null) name = safeName(wantedName);
        if (name.isEmpty()) name = "game-" + key;
        String sys = (system == null || system.isEmpty()) ? systemForName(name) : system;
        if (!DIR.containsKey(sys)) { c.disconnect(); event(id, "error", "{\"code\":\"need_system\",\"name\":" + q(name) + "}"); return; }
        long total = -1;
        String cr = c.getHeaderField("Content-Range");
        if (resumed && cr != null && cr.contains("/")) { try { total = Long.parseLong(cr.substring(cr.indexOf('/') + 1).trim()); } catch (Exception ignored) { } }
        else { long len = c.getContentLengthLong(); if (len >= 0) total = len + have; }
        File dir = new File(root, DIR.get(sys));
        dir.mkdirs();
        long done = have, lastEmit = 0;
        byte[] buf = new byte[1 << 16];
        try (InputStream in = c.getInputStream(); RandomAccessFile out = new RandomAccessFile(part, "rw")) {
            out.seek(have);
            int n;
            while ((n = in.read(buf)) > 0) {
                if (cancel.get()) { out.close(); c.disconnect(); event(id, "cancelled", "{\"name\":" + q(name) + "}"); return; }
                out.write(buf, 0, n);
                done += n;
                long now = System.currentTimeMillis();
                if (now - lastEmit > 300) { lastEmit = now; event(id, "progress", "{\"name\":" + q(name) + ",\"system\":" + q(sys) + ",\"done\":" + done + ",\"total\":" + total + "}"); }
            }
        } catch (java.io.IOException e) {
            // keep the .part file: the next try continues from here
            event(id, "error", "{\"code\":\"network\",\"name\":" + q(name) + ",\"done\":" + done + ",\"total\":" + total + "}");
            return;
        }
        if (total > 0 && done < total) { event(id, "error", "{\"code\":\"network\",\"name\":" + q(name) + ",\"done\":" + done + ",\"total\":" + total + "}"); return; }
        if ("zip".equals(ext(name))) {
            File rom = extractRom(part, dir, sys);
            if (rom != null) {
                part.delete();
                event(id, "done", "{\"name\":" + q(rom.getName()) + ",\"system\":" + q(sys) + ",\"path\":" + q(rom.getAbsolutePath()) + ",\"size\":" + rom.length() + ",\"unzipped\":true}");
                return;
            }
        }
        File dest = uniqueFile(dir, name);
        if (!part.renameTo(dest)) {
            java.nio.file.Files.copy(part.toPath(), dest.toPath());
            part.delete();
        }
        event(id, "done", "{\"name\":" + q(dest.getName()) + ",\"system\":" + q(sys) + ",\"path\":" + q(dest.getAbsolutePath()) + ",\"size\":" + dest.length() + "}");
    }
}
