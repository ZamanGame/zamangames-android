package com.sanasoftware.zamangames;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Downloads the official PS3 firmware (PS3UPDAT.PUP) straight from Sony's update server for the RPCS3 core. Nothing is hosted or bundled by us. */
final class Ps3Firmware {
    static final String LIST = "http://fus01.ps3.update.playstation.net/update/ps3/list/us/ps3-updatelist.txt";
    static final long MIN_SIZE = 150L * 1024 * 1024, MAX_SIZE = 400L * 1024 * 1024;
    // CDN=http://dus01.ps3.update.playstation.net/update/ps3/image/us/2026_0318_<md5>/PS3UPDAT.PUP;
    private static final Pattern CDN = Pattern.compile("CDN=(http://[a-z0-9]+\\.ps3\\.update\\.playstation\\.net/update/ps3/image/[a-z]+/[0-9]{4}_[0-9]{4}_([0-9a-f]{32})/PS3UPDAT\\.PUP);");
    interface Progress { void on(long done, long total); }

    static File file(Context c) { File d = new File(new File(c.getFilesDir(), "system"), "rpcs3"); d.mkdirs(); return new File(d, "PS3UPDAT.PUP"); }
    static boolean present(Context c) { File f = file(c); return f.isFile() && f.length() >= MIN_SIZE; }

    private static final Pattern VER = Pattern.compile("ImageVersion=([0-9a-fA-F]{1,8});");

    /** {url, md5, imageVersion hex} of the newest full firmware image (PS3UPDAT.PUP, never PS3PATCH) in Sony's list, or null. Pure parsing, host and path are pattern checked. */
    static String[] parseList(String text) {
        if (text == null) return null;
        String[] best = null; long bestV = -1;
        for (String line : text.split("\\r?\\n")) {
            Matcher m = CDN.matcher(line);
            if (!m.find()) continue;
            Matcher v = VER.matcher(line);
            long ver = 0;
            if (v.find()) { try { ver = Long.parseLong(v.group(1), 16); } catch (NumberFormatException e) { ver = 0; } }
            if (ver > bestV) { bestV = ver; best = new String[]{m.group(1), m.group(2), Long.toHexString(ver)}; }
        }
        return best;
    }

    static File marker(Context c) { return new File(file(c).getParentFile(), "PS3UPDAT.PUP.ver"); }
    private static String readMarker(Context c) { try { return new String(java.nio.file.Files.readAllBytes(marker(c).toPath()), "UTF-8").trim(); } catch (Exception e) { return ""; } }
    private static String md5Of(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        try (InputStream in = new java.io.FileInputStream(f)) { byte[] b = new byte[64 * 1024]; int n; while ((n = in.read(b)) > 0) md.update(b, 0, n); }
        StringBuilder sb = new StringBuilder(); for (byte x : md.digest()) sb.append(String.format("%02x", x & 255));
        return sb.toString();
    }

    /** Fetches Sony's list and returns the newest entry, or null if it cannot be read. */
    private static String[] newest() {
        try {
            java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(LIST).openConnection();
            h.setConnectTimeout(10000); h.setReadTimeout(10000);
            if (h.getResponseCode() != 200) return null;
            try (InputStream in = h.getInputStream()) { java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(); byte[] b = new byte[4096]; int n, t = 0; while ((n = in.read(b)) > 0) { t += n; if (t > 100_000) return null; bo.write(b, 0, n); } return parseList(bo.toString("UTF-8")); }
        } catch (Exception e) { ZgLog.w("ps3fw", "list failed", e); return null; }
    }

    /**
     * The one firmware path: ask Sony for the newest PS3UPDAT.PUP, download it if we do not already hold exactly that build, verify size, "SCEUF" header and MD5.
     * "ok" (new file stored), "have" (already the newest, or Sony unreachable while a file is present), or a failure: "list", "network", "size", "magic", "md5".
     */
    static String install(Context c, Progress pr) {
        boolean had = present(c);
        File out = file(c), tmp = new File(out.getParentFile(), "PS3UPDAT.PUP.part");
        try {
            String[] u = newest();
            if (u == null) return had ? "have" : "list";
            if (had) {
                String mk = readMarker(c);
                if (mk.equals(u[2] + " " + u[1])) return "have";
                if (md5Of(out).equals(u[1])) { writeMarker(c, u); return "have"; }   // file from an older app version, already the newest build
            }
            java.net.HttpURLConnection d = (java.net.HttpURLConnection) new java.net.URL(u[0]).openConnection();
            d.setConnectTimeout(15000); d.setReadTimeout(30000);
            if (d.getResponseCode() != 200) return "network";
            long total = d.getContentLengthLong();
            if (total < MIN_SIZE || total > MAX_SIZE) return "size";
            MessageDigest md = MessageDigest.getInstance("MD5");
            long done = 0, lastEv = 0;
            try (InputStream in = d.getInputStream(); FileOutputStream o = new FileOutputStream(tmp)) {
                byte[] b = new byte[64 * 1024]; int n;
                while ((n = in.read(b)) > 0) { o.write(b, 0, n); md.update(b, 0, n); done += n; if (done > MAX_SIZE) { tmp.delete(); return "size"; } long now = System.currentTimeMillis(); if (pr != null && now - lastEv > 400) { lastEv = now; pr.on(done, total); } }
            }
            if (done != total) { tmp.delete(); return "network"; }
            byte[] head = new byte[5]; try (java.io.FileInputStream fi = new java.io.FileInputStream(tmp)) { if (fi.read(head) != 5 || !new String(head, "ISO-8859-1").equals("SCEUF")) { tmp.delete(); return "magic"; } }
            StringBuilder sb = new StringBuilder(); for (byte x : md.digest()) sb.append(String.format("%02x", x & 255));
            if (!sb.toString().equals(u[1])) { tmp.delete(); return "md5"; }
            if (!tmp.renameTo(out)) { tmp.delete(); return "network"; }
            writeMarker(c, u);
            if (pr != null) pr.on(total, total);
            return "ok";
        } catch (Exception e) { tmp.delete(); ZgLog.w("ps3fw", "download failed", e); return "network"; }
    }

    private static void writeMarker(Context c, String[] u) { try { java.nio.file.Files.write(marker(c).toPath(), (u[2] + " " + u[1]).getBytes("UTF-8")); } catch (Exception e) { ZgLog.w("ps3fw", "marker", e); } }

    /** UI error code for a failed install result. */
    static String errorCode(String r) { return "size".equals(r) ? "fw_size" : "magic".equals(r) ? "fw_magic" : "md5".equals(r) ? "fw_md5" : "list".equals(r) ? "fw_list" : "network"; }
}
