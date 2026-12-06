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
                {"atari", "Atari"}, {"psx", "PS1"}, {"psp", "PSP"}, {"n64", "N64"}, {"nds", "NDS"}, {"dc", "Dreamcast"},
                {"ps2", "PS2"}, {"ps3", "PS3"}, {"saturn", "Saturn"}, {"gc", "GameCube"}, {"wii", "Wii"}};
        for (String[] x : d) DIR.put(x[0], x[1]);
        String[][] e = {{"nes", "nes"}, {"sfc", "snes"}, {"smc", "snes"}, {"gb", "gb"}, {"gbc", "gbc"}, {"gba", "gba"}, {"md", "genesis"}, {"gen", "genesis"}, {"smd", "genesis"},
                {"sms", "mastersystem"}, {"a26", "atari"}, {"n64", "n64"}, {"z64", "n64"}, {"v64", "n64"}, {"nds", "nds"}, {"gdi", "dc"}, {"cdi", "dc"}, {"cso", "psp"}, {"gcm", "gc"}, {"gcz", "gc"}, {"wbfs", "wii"}};
        for (String[] x : e) EXT.put(x[0], x[1]);
    }

    static String ext(String name) {
        if (name == null) return "";
        int i = name.lastIndexOf('.');
        return i < 0 ? "" : name.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    /** Disc-image extensions shared by several systems: the system comes from the game the user tapped, not from the file. */
    static boolean isSharedDiscExt(String name) { String x = ext(name); return x.equals("rvz") || x.equals("wia") || x.equals("zso") || x.equals("ciso") || x.equals("chd") || x.equals("iso") || x.equals("cue") || x.equals("pbp") || x.equals("m3u"); }

    /** Looks inside a disc file for a hard sign of its console: "psp", "psx", "ps2", "ps3", "gc", "wii", "saturn", "dc" or "" when the disc says nothing we know. The extension never decides here. */
    static String sniffSystem(File f) { return sniffInfo(f).optString("sniff", ""); }

    /** {sniff, kind, lsize}: the system found inside the file, "dvd" or "cd" for disc images, and the size of the disc itself in bytes (for a CHD, not the packed size). */
    static org.json.JSONObject sniffInfo(File f) {
        org.json.JSONObject o = new org.json.JSONObject();
        String x = ext(f.getName());
        String sys = ""; String kind = ""; long lsize = f.length();
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            long len = r.length();
            if (x.equals("pbp")) {
                if (len < 0x30) return o.put("sniff", "");
                byte[] h = new byte[0x28]; r.readFully(h);
                long psar = (h[0x24] & 0xffL) | ((h[0x25] & 0xffL) << 8) | ((h[0x26] & 0xffL) << 16) | ((h[0x27] & 0xffL) << 24);
                if (psar <= 0 || psar + 8 > len) sys = "psp";
                else {
                    r.seek(psar); byte[] m = new byte[8]; r.readFully(m);
                    String s = new String(m, java.nio.charset.StandardCharsets.ISO_8859_1);
                    sys = (s.startsWith("PSISOIMG") || s.startsWith("PSTITLEI")) ? "psx" : "psp";
                }
            } else if (x.equals("chd")) {
                String[] res = sniffChdInfo(r, len);
                sys = res[0]; kind = res[1]; lsize = Long.parseLong(res[2]);
            } else if (x.equals("iso") || x.equals("bin") || x.equals("img") || x.equals("mdf") || x.equals("gcm")) {
                DiscId.Src src = DiscId.forFile(r, len);
                if (src != null) { sys = DiscId.identify(src); kind = len > 900L * 1024 * 1024 ? "dvd" : (src instanceof DiscId.FileSrc && ((DiscId.FileSrc) src).unit == 2352 ? "cd" : ""); }
            } else if (x.equals("cue")) {
                File bin = firstCueFile(f);
                if (bin != null && bin.isFile()) {
                    try (RandomAccessFile rb = new RandomAccessFile(bin, "r")) { DiscId.Src src = DiscId.forFile(rb, rb.length()); if (src != null) sys = DiscId.identify(src); kind = "cd"; lsize = rb.length(); }
                }
            } else if (x.equals("cso") || x.equals("zso") || x.equals("ciso")) {
                CsoSrc c = CsoSrc.open(r, len);
                if (c != null) { sys = DiscId.identify(c); lsize = c.total; kind = "dvd"; }
            } else if (x.equals("rvz") || x.equals("wia")) {
                byte[] h = new byte[0x58 + 0x20]; r.readFully(h);
                sys = DiscId.identify(new DiscId.Src() { public byte[] user(int lba) throws java.io.IOException { if (lba != 0) throw new java.io.IOException("x"); byte[] b = new byte[2048]; System.arraycopy(h, 0x58, b, 0, 0x20); return b; } public byte[] head() { return new byte[32]; } });
                kind = "dvd";
            } else if (x.equals("wbfs")) { sys = "wii"; kind = "dvd"; }
        } catch (Exception e) { ZgLog.w("download", "sniff failed", e); }
        try { o.put("sniff", sys).put("kind", kind).put("lsize", lsize); } catch (org.json.JSONException ignored) { }
        return o;
    }

    /** First FILE name of a .cue, resolved next to it. */
    static File firstCueFile(File cue) {
        try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.FileReader(cue))) {
            String l; int n = 0;
            while ((l = br.readLine()) != null && n++ < 200) {
                String t = l.trim();
                if (t.toUpperCase(Locale.ROOT).startsWith("FILE")) {
                    int a = t.indexOf('"'), b = t.lastIndexOf('"');
                    String name = a >= 0 && b > a ? t.substring(a + 1, b) : t.substring(4).trim().split("\\s+")[0];
                    return new File(cue.getParentFile(), safeName(name));
                }
            }
        } catch (Exception ignored) { }
        return null;
    }

    /** CSO / ZSO / CISO: block-compressed ISO. Only enough to read sectors while identifying. */
    static final class CsoSrc implements DiscId.Src {
        final RandomAccessFile f; final long total; final int block, align; final long[] idx; final boolean zso;
        private CsoSrc(RandomAccessFile f, long total, int block, int align, long[] idx, boolean zso) { this.f = f; this.total = total; this.block = block; this.align = align; this.idx = idx; this.zso = zso; }
        static CsoSrc open(RandomAccessFile f, long len) throws java.io.IOException {
            if (len < 24) return null;
            byte[] h = new byte[24]; f.seek(0); f.readFully(h);
            String m = new String(h, 0, 4, java.nio.charset.StandardCharsets.ISO_8859_1);
            boolean zso = m.equals("ZISO");
            if (!m.equals("CISO") && !zso) return null;
            long total = (h[8] & 0xffL) | ((h[9] & 0xffL) << 8) | ((h[10] & 0xffL) << 16) | ((h[11] & 0xffL) << 24) | ((h[12] & 0xffL) << 32) | ((h[13] & 0xffL) << 40);
            int block = (h[16] & 255) | ((h[17] & 255) << 8) | ((h[18] & 255) << 16) | ((h[19] & 255) << 24);
            int align = h[21] & 255;
            if (block < 2048 || block > (1 << 20) || total <= 0) return null;
            long blocks = (total + block - 1) / block;
            if (blocks > 4_000_000L || 24 + (blocks + 1) * 4 > len) return null;
            int n = (int) Math.min(blocks + 1, 200000);   // the first part is enough: system area, volume descriptor and the root directory
            byte[] ib = new byte[n * 4]; f.seek(24); f.readFully(ib);
            long[] idx = new long[n];
            for (int i = 0; i < n; i++) idx[i] = (ib[i * 4] & 0xffL) | ((ib[i * 4 + 1] & 0xffL) << 8) | ((ib[i * 4 + 2] & 0xffL) << 16) | ((ib[i * 4 + 3] & 0xffL) << 24);
            return new CsoSrc(f, total, block, align, idx, zso);
        }
        public byte[] head() throws java.io.IOException { return user(0); }
        public byte[] user(int lba) throws java.io.IOException {
            long off = (long) lba * 2048; int bi = (int) (off / block);
            if (bi + 1 >= idx.length) throw new java.io.IOException("past index");
            long a = idx[bi], b = idx[bi + 1]; boolean raw = (a & 0x80000000L) != 0;
            long start = (a & 0x7fffffffL) << align, end = (b & 0x7fffffffL) << align;
            if (end <= start || end - start > block * 2L) throw new java.io.IOException("bad block");
            byte[] c = new byte[(int) (end - start)]; f.seek(start); f.readFully(c);
            byte[] out = new byte[block];
            if (raw) System.arraycopy(c, 0, out, 0, Math.min(c.length, block));
            else if (zso) lz4(c, out);
            else {
                java.util.zip.Inflater inf = new java.util.zip.Inflater(true);
                try { inf.setInput(c); int got = 0; while (got < block) { int r = inf.inflate(out, got, block - got); if (r == 0 && (inf.finished() || inf.needsInput())) break; got += r; } }
                catch (java.util.zip.DataFormatException e) { throw new java.io.IOException(e); } finally { inf.end(); }
            }
            byte[] res = new byte[2048]; System.arraycopy(out, (int) (off % block), res, 0, 2048); return res;
        }
        private static void lz4(byte[] in, byte[] out) throws java.io.IOException {
            int ip = 0, op = 0;
            while (ip < in.length && op < out.length) {
                int tok = in[ip++] & 255; int ll = tok >> 4;
                if (ll == 15) { int b; do { b = in[ip++] & 255; ll += b; } while (b == 255); }
                if (op + ll > out.length) ll = out.length - op;
                System.arraycopy(in, ip, out, op, ll); ip += ll; op += ll;
                if (ip >= in.length || op >= out.length) break;
                int off = (in[ip] & 255) | ((in[ip + 1] & 255) << 8); ip += 2;
                int ml = tok & 15; if (ml == 15) { int b; do { b = in[ip++] & 255; ml += b; } while (b == 255); } ml += 4;
                if (off == 0 || off > op) throw new java.io.IOException("lz4");
                for (int k = 0; k < ml && op < out.length; k++) { out[op] = out[op - off]; op++; }
            }
        }
    }

    /** CHD v5. Returns {system, kind, logicalBytes}. A GD-ROM tag means Dreamcast. Everything else is read from the disc inside (ISO9660, SYSTEM.CNF, boot headers). */
    static String sniffChd(RandomAccessFile r, long len) throws java.io.IOException { return sniffChdInfo(r, len)[0]; }
    static String[] sniffChdInfo(RandomAccessFile r, long len) throws java.io.IOException {
        String[] none = {"", "", String.valueOf(len)};
        if (len < 124) return none;
        byte[] h = new byte[124]; r.readFully(h);
        if (!new String(h, 0, 8, java.nio.charset.StandardCharsets.ISO_8859_1).equals("MComprHD")) return none;
        if (be32(h, 12) != 5) return none;
        long off = be64(h, 48); boolean gd = false, dvdTag = false;
        for (int i = 0; i < 64 && off > 0 && off + 16 <= len; i++) {
            r.seek(off); byte[] m = new byte[16]; r.readFully(m);
            String tag = new String(m, 0, 4, java.nio.charset.StandardCharsets.ISO_8859_1);
            if (tag.equals("CHGD") || tag.equals("CHGT")) gd = true;
            if (tag.equals("DVD ")) dvdTag = true;
            off = be64(m, 8);
        }
        long logical = be64(h, 32);
        if (gd) return new String[]{"dc", "cd", String.valueOf(logical)};
        String kind = dvdTag ? "dvd" : "cd";
        try {
            ChdReader c = new ChdReader(r, len);
            if (c.open()) return new String[]{c.identify(), c.isDvd() ? "dvd" : "cd", String.valueOf(c.logicalBytes())};
        } catch (Exception e) { ZgLog.w("download", "chd content read failed", e); }
        return new String[]{"", kind, String.valueOf(logical)};
    }
    private static long be32(byte[] b, int o) { return ((b[o] & 0xffL) << 24) | ((b[o + 1] & 0xffL) << 16) | ((b[o + 2] & 0xffL) << 8) | (b[o + 3] & 0xffL); }
    private static long be64(byte[] b, int o) { return (be32(b, o) << 32) | be32(b, o + 4); }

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

    static android.content.Context appCtx;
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
        final long t0 = System.currentTimeMillis();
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
        long done = have, lastEmit = 0; final long done0 = have, ttfb = System.currentTimeMillis() - t0, tBody = System.currentTimeMillis(); final String dlHost = c.getURL().getHost();
        byte[] buf = new byte[1 << 18];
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
        try { if (appCtx != null) Diag.download(appCtx, "library", dlHost, done - done0, ttfb, System.currentTimeMillis() - tBody, 0); } catch (Throwable ignored) { }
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
