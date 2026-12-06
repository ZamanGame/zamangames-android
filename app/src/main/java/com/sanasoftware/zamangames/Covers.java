package com.sanasoftware.zamangames;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Box art from the public libretro-thumbnails repos (the same source RetroArch uses). Cached on the phone. Nothing is bundled. */
final class Covers {
    private Covers() {}

    private static final Map<String, String> REPO = new HashMap<>();
    static {
        REPO.put("nes", "Nintendo_-_Nintendo_Entertainment_System");
        REPO.put("snes", "Nintendo_-_Super_Nintendo_Entertainment_System");
        REPO.put("gb", "Nintendo_-_Game_Boy");
        REPO.put("gbc", "Nintendo_-_Game_Boy_Color");
        REPO.put("gba", "Nintendo_-_Game_Boy_Advance");
        REPO.put("genesis", "Sega_-_Mega_Drive_-_Genesis");
        REPO.put("mastersystem", "Sega_-_Master_System_-_Mark_III");
        REPO.put("atari", "Atari_-_2600");
        REPO.put("psx", "Sony_-_PlayStation");
        REPO.put("psp", "Sony_-_PlayStation_Portable");
        REPO.put("n64", "Nintendo_-_Nintendo_64");
        REPO.put("nds", "Nintendo_-_Nintendo_DS");
        REPO.put("dc", "Sega_-_Dreamcast");
        REPO.put("ps2", "Sony_-_PlayStation_2");
        REPO.put("ps3", "Sony_-_PlayStation_3");
        REPO.put("saturn", "Sega_-_Saturn");
        REPO.put("segacd", "Sega_-_Mega-CD_-_Sega_CD");
        REPO.put("gc", "Nintendo_-_GameCube");
        REPO.put("wii", "Nintendo_-_Wii");
    }

    static String key(String path) { return Integer.toHexString(path.hashCode()); }
    private static File dir(Context c) { File d = new File(c.getFilesDir(), "covers"); d.mkdirs(); return d; }

    /** "data:image/jpeg;base64,..." or "" when there is no cover yet. */
    static String get(Context c, String path) {
        File f = new File(dir(c), key(path) + ".jpg");
        if (!f.exists()) return "";
        try {
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192]; int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
            in.close();
            return "data:image/jpeg;base64," + Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) { return ""; }
    }

    static String baseName(String path) {
        String n = path.substring(path.lastIndexOf('/') + 1);
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(0, dot) : n;
    }

    static String clean(String s) { return s.replaceAll("[&*/:`<>?\\\\|]", "_"); }

    static List<String> candidates(String base) {
        List<String> out = new ArrayList<>();
        out.add(clean(base));
        String title = base.replaceAll("\\s*[\\(\\[].*?[\\)\\]]", "").trim();
        if (!title.isEmpty()) for (String r : new String[]{"(USA)", "(Europe)", "(World)", "(Japan)", "(USA, Europe)"}) out.add(clean(title + " " + r));
        return out;
    }

    // ---- name matching against the repo's real file list (exact-name guessing missed most games) ----
    static String normKey(String name) {
        String t = name.replaceAll("\\s*[\\(\\[].*?[\\)\\]]", " ").trim();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(.*?),\\s*(The|A|An)(\\s*-.*|\\s*:.*)?$", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(t);
        if (m.matches()) t = m.group(2) + " " + m.group(1) + (m.group(3) == null ? "" : m.group(3));
        t = t.toLowerCase(java.util.Locale.ROOT).replace("&", " and ").replace("'", "").replace("\u2019", "");
        StringBuilder sb = new StringBuilder();
        for (String w : t.split("[^a-z0-9]+")) {
            if (w.isEmpty()) continue;
            if (sb.length() == 0 && (w.equals("the") || w.equals("a") || w.equals("an"))) continue;
            switch (w) { case "i": w = "1"; break; case "ii": w = "2"; break; case "iii": w = "3"; break; case "iv": w = "4"; break; case "v": w = "5"; break; case "vi": w = "6"; break; case "vii": w = "7"; break; case "viii": w = "8"; break; case "ix": w = "9"; break; case "x": w = "10"; break; default: }
            if (sb.length() > 0) sb.append(' ');
            sb.append(w);
        }
        return sb.toString();
    }

    /** Nice display title from a repo file name: no region tags, "Name, The" becomes "The Name". */
    static String title(String file) {
        String t = file.replaceAll("\\s*[\\(\\[].*?[\\)\\]]", " ").trim();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(.*?),\\s*(The|A|An)(\\s*-.*|\\s*:.*)?$", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(t);
        if (m.matches()) t = m.group(2) + " " + m.group(1) + (m.group(3) == null ? "" : m.group(3));
        return t.replaceAll("\\s+", " ").trim();
    }

    static String savedTitle(Context c, String path) {
        File f = new File(dir(c), key(path) + ".name");
        try { return f.exists() ? new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8) : ""; } catch (Exception e) { return ""; }
    }

    static void saveTitle(Context c, String path, String title) {
        try { java.nio.file.Files.write(new File(dir(c), key(path) + ".name").toPath(), title.getBytes(java.nio.charset.StandardCharsets.UTF_8)); } catch (Exception ignored) { }
    }

    static void clearMisses(Context c) { File[] l = dir(c).listFiles(); if (l != null) for (File f : l) if (f.getName().endsWith(".miss")) f.delete(); }

    private static int rank(String file) {
        String f = file.toLowerCase(java.util.Locale.ROOT);
        int r = f.contains("(usa") ? 0 : f.contains("(world") ? 1 : f.contains("(europe") ? 2 : 3;
        if (f.contains("(rev") || f.contains("(beta") || f.contains("(proto") || f.contains("(demo") || f.contains("(unl") || f.contains("(sample") || f.contains("(kiosk")) r += 10;
        return r;
    }

    /** Best file (without extension) for the wanted title, or null. Same normalized title wins; otherwise a close word overlap (0.8+). */
    static String pickBest(List<String> files, String wanted) {
        String want = normKey(wanted); if (want.isEmpty()) return null;
        java.util.Set<String> ww = new java.util.HashSet<>(java.util.Arrays.asList(want.split(" ")));
        String best = null; int br = 1000; double bs = 0;
        for (String f : files) {
            String k = normKey(f); if (k.isEmpty()) continue;
            double sc;
            if (k.equals(want) || k.replace(" ", "").equals(want.replace(" ", ""))) sc = 2;   // crashbash = Crash Bash
            else { java.util.Set<String> fw = new java.util.HashSet<>(java.util.Arrays.asList(k.split(" "))); int in = 0; for (String w : fw) if (ww.contains(w)) in++; sc = (double) in / (fw.size() + ww.size() - in); if (sc < 0.8) continue; }
            int r = rank(f);
            if (sc > bs || (sc == bs && r < br)) { best = f; bs = sc; br = r; }
        }
        return best;
    }

    private static String http(String url) {
        byte[] b = download(url, true); return b == null ? null : new String(b, java.nio.charset.StandardCharsets.UTF_8);
    }

    /** File names (no extension) in the repo folder, cached on the phone for 30 days. null on a network failure. */
    static List<String> index(Context c, String repo, String folder) {
        File cache = new File(dir(c), "idx-" + repo + "-" + folder + ".txt");
        try {
            if (cache.exists() && System.currentTimeMillis() - cache.lastModified() < 30L * 86400000L) {
                return java.util.Arrays.asList(new String(java.nio.file.Files.readAllBytes(cache.toPath()), java.nio.charset.StandardCharsets.UTF_8).split("\n"));
            }
        } catch (Exception ignored) { }
        if (System.currentTimeMillis() < apiBlockedUntil) return null;
        String root = http("https://api.github.com/repos/libretro-thumbnails/" + repo + "/git/trees/master");
        if (root == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"path\":\"" + folder + "\"[^}]*?\"sha\":\"([0-9a-f]+)\"").matcher(root);
        if (!m.find()) return new ArrayList<>();
        String tree = http("https://api.github.com/repos/libretro-thumbnails/" + repo + "/git/trees/" + m.group(1));
        if (tree == null) return null;
        List<String> out = new ArrayList<>();
        java.util.regex.Matcher p = java.util.regex.Pattern.compile("\"path\":\"([^\"]+)\\.png\"").matcher(tree);
        while (p.find()) out.add(p.group(1).replace("\\u0026", "&").replace("\\\"", "\""));
        try { java.nio.file.Files.write(cache.toPath(), String.join("\n", out).getBytes(java.nio.charset.StandardCharsets.UTF_8)); } catch (Exception ignored) { }
        return out;
    }

    static boolean netFailed;
    /** After GitHub's anonymous API limit (403/429) stop calling the API for 15 minutes; covers still try the direct file names. */
    static volatile long apiBlockedUntil;

    private static byte[] download(String url) { return download(url, false); }
    private static byte[] download(String url, boolean api) {
        try {
            HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
            h.setConnectTimeout(8000); h.setReadTimeout(12000);
            h.setRequestProperty("User-Agent", "ZamanGames");
            if (api) h.setRequestProperty("Accept", "application/vnd.github+json");
            int code = h.getResponseCode();
            if (code != 200) { h.disconnect(); if (code >= 500 || code == 403 || code == 429) netFailed = true; if (api && (code == 403 || code == 429)) apiBlockedUntil = System.currentTimeMillis() + 900000L; return null; }
            InputStream in = h.getInputStream();
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192]; int n; int total = 0;
            while ((n = in.read(b)) > 0) { o.write(b, 0, n); total += n; if (total > (api ? 4_000_000 : 3_000_000)) { h.disconnect(); return null; } }
            in.close(); h.disconnect();
            return o.toByteArray();
        } catch (Exception e) { netFailed = true; return null; }
    }

    private static boolean save(byte[] data, File out) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            int s = 1; while (o.outWidth / (s * 2) >= 240) s *= 2;
            o = new BitmapFactory.Options(); o.inSampleSize = s;
            Bitmap bm = BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (bm == null) return false;
            java.io.FileOutputStream fo = new java.io.FileOutputStream(out);
            bm.compress(Bitmap.CompressFormat.JPEG, 82, fo); fo.close(); bm.recycle();
            return true;
        } catch (Exception e) { return false; }
    }

    /** Tries to fetch one cover: box art first, then the title screen. Returns true when a new cover file was saved. A miss is remembered for 3 days, but never when the network failed. */
    static boolean fetch(Context c, String path, String system) {
        String repo = REPO.get(system);
        if (repo == null) { ZgLog.w("cover", "no cover source for system=" + system); return false; }
        File out = new File(dir(c), key(path) + ".jpg");
        File miss = new File(dir(c), key(path) + ".miss");
        if (out.exists()) return false;
        if (miss.exists() && System.currentTimeMillis() - miss.lastModified() < 86400000L) return false;
        netFailed = false;
        String base = baseName(path);
        for (String folder : new String[]{"Named_Boxarts", "Named_Titles"}) {
            List<String> names = index(c, repo, folder);
            String hit = names == null ? null : pickBest(names, base);
            if (hit == null && folder.equals("Named_Boxarts")) { for (String cand : candidates(base)) { byte[] d = fetchPng(repo, folder, cand); if (d != null && save(d, out)) return true; } }
            if (hit != null) { byte[] d = fetchPng(repo, folder, hit); if (d != null && save(d, out)) { try { java.nio.file.Files.write(new File(dir(c), key(path) + ".name").toPath(), title(hit).getBytes(java.nio.charset.StandardCharsets.UTF_8)); } catch (Exception ignored) { } return true; } }
        }
        if (netFailed) { ZgLog.w("cover", "network failed system=" + system + " game=" + baseName(path)); return false; }
        ZgLog.w("cover", "no match system=" + system + " game=" + baseName(path) + " (index " + (index(c, repo, "Named_Boxarts") == null ? "unavailable" : "ok") + ")");
        try { miss.createNewFile(); miss.setLastModified(System.currentTimeMillis()); } catch (Exception e) { }
        return false;
    }

    private static byte[] fetchPng(String repo, String folder, String name) {
        try { return download("https://raw.githubusercontent.com/libretro-thumbnails/" + repo + "/master/" + folder + "/" + URLEncoder.encode(clean(name), "UTF-8").replace("+", "%20") + ".png"); } catch (Exception e) { return null; }
    }
}
