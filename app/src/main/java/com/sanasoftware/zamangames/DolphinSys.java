package com.sanasoftware.zamangames;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * The Dolphin "Sys" data folder (per-game settings database, shaders, language files) that the Dolphin libretro core needs next to the system folder.
 * Fetched from libretro's own published Dolphin.zip the first time a GameCube or Wii game is opened. Nothing is bundled by us.
 * No BIOS, IPL, firmware or game files are taken from it (see accept). dsp_rom.bin / dsp_coef.bin are skipped while SKIP_DSP is true: their origin is not proven.
 */
final class DolphinSys {
    static final String URL = "https://buildbot.libretro.com/assets/system/Dolphin.zip";
    static final boolean SKIP_DSP = true;   // one-line switch: set to false to also take dsp_rom.bin and dsp_coef.bin
    static final long MIN_SIZE = 500_000L, MAX_SIZE = 40L * 1024 * 1024;
    private static final String PREFIX = "dolphin-emu/Sys/";
    interface Progress { void on(long done, long total); }

    static File root(Context c) { return new File(new File(c.getFilesDir(), "system"), "dolphin-emu/Sys"); }
    static File marker(Context c) { return new File(root(c), ".zg-sys-ok"); }
    static boolean present(Context c) { return marker(c).isFile() && new File(root(c), "GameSettings").isDirectory(); }

    /** Which zip entry names are taken, as a path relative to Sys/, or null to skip. Pure, so it is unit-tested. */
    static String accept(String entry) {
        if (entry == null || !entry.startsWith(PREFIX) || entry.endsWith("/")) return null;
        String rel = entry.substring(PREFIX.length());
        if (rel.isEmpty() || rel.contains("..") || rel.startsWith("/") || rel.contains("\\")) return null;
        String low = rel.toLowerCase(java.util.Locale.US);
        String base = low.substring(low.lastIndexOf('/') + 1);
        if (base.contains("ipl") || base.contains("bios") || low.endsWith(".iso") || low.endsWith(".wad") || low.endsWith(".rvz") || low.endsWith(".gcm")) return null;   // never firmware or game images
        if (SKIP_DSP && (base.equals("dsp_rom.bin") || base.equals("dsp_coef.bin"))) return null;
        return rel;
    }

    /** "ok", "have", or "network", "size", "zip", "empty". */
    static String install(Context c, Progress pr) {
        if (present(c)) return "have";
        File tmp = new File(c.getCacheDir(), "dolphin-sys.zip");
        try {
            java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(URL).openConnection();
            h.setConnectTimeout(15000); h.setReadTimeout(20000); h.setInstanceFollowRedirects(true);
            if (h.getResponseCode() != 200) { ZgLog.w("dolphinsys", "http " + h.getResponseCode()); return "network"; }
            long total = h.getContentLengthLong(), tot = 0;
            if (total > MAX_SIZE) return "size";
            try (InputStream in = h.getInputStream(); FileOutputStream o = new FileOutputStream(tmp)) {
                byte[] b = new byte[65536]; int n; long last = 0;
                while ((n = in.read(b)) > 0) { tot += n; if (tot > MAX_SIZE) return "size"; o.write(b, 0, n); long now = System.currentTimeMillis(); if (pr != null && now - last > 300) { last = now; pr.on(tot, total); } }
            }
            if (tot < MIN_SIZE) return "size";
            if (pr != null) pr.on(tot, tot);
            File dst = new File(c.getFilesDir(), "system/dolphin-emu/Sys.new");
            deleteAll(dst); dst.mkdirs();
            int files = 0;
            try (ZipInputStream z = new ZipInputStream(new java.io.BufferedInputStream(new java.io.FileInputStream(tmp)))) {
                ZipEntry e;
                while ((e = z.getNextEntry()) != null) {
                    String rel = accept(e.getName());
                    if (rel == null) continue;
                    File f = new File(dst, rel);
                    if (!f.getCanonicalPath().startsWith(dst.getCanonicalPath() + File.separator)) continue;
                    f.getParentFile().mkdirs();
                    try (FileOutputStream fo = new FileOutputStream(f)) { byte[] b = new byte[65536]; int n; long w = 0; while ((n = z.read(b)) > 0) { w += n; if (w > 30L * 1024 * 1024) throw new java.io.IOException("entry too big"); fo.write(b, 0, n); } }
                    files++;
                }
            }
            if (files < 50 || !new File(dst, "GameSettings").isDirectory()) { ZgLog.w("dolphinsys", "zip had " + files + " usable files"); deleteAll(dst); return "empty"; }
            File fin = root(c); deleteAll(fin);
            if (!dst.renameTo(fin)) return "zip";
            java.nio.file.Files.write(marker(c).toPath(), ("files=" + files + " skipDsp=" + SKIP_DSP).getBytes("UTF-8"));
            ZgLog.w("dolphinsys", "installed " + files + " files, skipDsp=" + SKIP_DSP);
            return "ok";
        } catch (Exception e) { ZgLog.w("dolphinsys", "install failed", e); return e instanceof java.util.zip.ZipException ? "zip" : "network"; }
        finally { tmp.delete(); }
    }

    static String errorCode(String r) { return "size".equals(r) ? "sys_size" : "zip".equals(r) || "empty".equals(r) ? "sys_bad" : "network"; }

    private static void deleteAll(File f) {
        File[] k = f.listFiles();
        if (k != null) for (File x : k) deleteAll(x);
        f.delete();
    }
}
