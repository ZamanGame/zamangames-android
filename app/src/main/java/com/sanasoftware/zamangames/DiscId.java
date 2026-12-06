package com.sanasoftware.zamangames;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Names the console of a disc image from what is written on the disc itself (ISO9660 listing, SYSTEM.CNF, boot headers). Works on ISO, raw BIN and CHD sources. */
final class DiscId {
    private DiscId() { }

    /** Sector access. user() is the 2048 data bytes of a sector; head() is the first sector as stored (raw 2352 on CD images). */
    interface Src {
        byte[] user(int lba) throws IOException;
        byte[] head() throws IOException;
    }

    /** A plain file: 2048-byte sectors (.iso) or raw 2352-byte sectors (.bin). */
    static final class FileSrc implements Src {
        private final RandomAccessFile f; private final long len; final int unit;
        FileSrc(RandomAccessFile f, long len, int unit) { this.f = f; this.len = len; this.unit = unit; }
        public byte[] user(int lba) throws IOException {
            long o = (long) lba * unit;
            if (o + unit > len) throw new IOException("past end");
            byte[] b = new byte[unit]; f.seek(o); f.readFully(b);
            if (unit == 2048) return b;
            int d = (b[15] & 255) == 2 ? 24 : 16;
            byte[] r = new byte[2048]; System.arraycopy(b, d, r, 0, 2048); return r;
        }
        public byte[] head() throws IOException { byte[] b = new byte[unit]; f.seek(0); f.readFully(b); return b; }
    }

    /** Picks 2048 or 2352 from the 12-byte CD sync pattern at the start. */
    static Src forFile(RandomAccessFile f, long len) throws IOException {
        if (len < 2048) return null;
        byte[] h = new byte[16]; f.seek(0); f.readFully(h);
        boolean sync = h[0] == 0 && (h[1] & 255) == 255 && (h[10] & 255) == 255 && h[11] == 0;
        return new FileSrc(f, len, sync && len >= 2352 ? 2352 : 2048);
    }

    private static int le32(byte[] b, int o) { return (b[o] & 255) | ((b[o + 1] & 255) << 8) | ((b[o + 2] & 255) << 16) | ((b[o + 3] & 255) << 24); }
    private static int be32(byte[] b, int o) { return ((b[o] & 255) << 24) | ((b[o + 1] & 255) << 16) | ((b[o + 2] & 255) << 8) | (b[o + 3] & 255); }
    private static String ascii(byte[] b, int o, int n) {
        if (o < 0 || o > b.length) return "";
        if (o + n > b.length) n = b.length - o;
        return new String(b, o, n, StandardCharsets.ISO_8859_1);
    }

    /** "psx", "ps2", "ps3", "psp", "saturn", "segacd", "dc", "gc", "wii", or "" when the disc says nothing we know. */
    static String identify(Src s) {
        try {
            byte[] head = s.head();
            for (int o = 0; o <= 16; o += 16) {
                String h = ascii(head, o, 16);
                if (h.startsWith("SEGA SEGASATURN")) return "saturn";
                if (h.startsWith("SEGADISCSYSTEM") || h.startsWith("SEGABOOTDISC")) return "segacd";
                if (h.startsWith("SEGA SEGAKATANA")) return "dc";
            }
            byte[] u0 = s.user(0);
            if (be32(u0, 0x1C) == 0xC2339F3D) return "gc";
            if (be32(u0, 0x18) == 0x5D1C9EA3) return "wii";
            if (ascii(u0, 0, 15).startsWith("SEGA SEGAKATANA")) return "dc";
            byte[] pvd = s.user(16);
            if (!ascii(pvd, 0, 6).equals("\u0001CD001")) return "";
            String sysId = ascii(pvd, 8, 32).trim().toUpperCase(Locale.ROOT);
            if (sysId.startsWith("PSP GAME")) return "psp";
            int rootLoc = le32(pvd, 158), rootLen = le32(pvd, 166);
            String found = "";
            for (int sct = 0; sct * 2048 < Math.min(rootLen, 32 * 2048); sct++) {
                byte[] d = s.user(rootLoc + sct);
                int p = 0;
                while (p < 2048) {
                    int rl = d[p] & 255; if (rl == 0) break;
                    int nl = d[p + 32] & 255;
                    String name = ascii(d, p + 33, nl).toUpperCase(Locale.ROOT);
                    int semi = name.indexOf(';'); if (semi >= 0) name = name.substring(0, semi);
                    if (name.equals("SYSTEM.CNF")) {
                        String r = cnfSystem(ascii(s.user(le32(d, p + 2)), 0, 2048));
                        if (!r.isEmpty()) return r;
                    } else if (name.equals("PSP_GAME") || name.equals("UMD_DATA.BIN")) found = "psp";
                    else if (name.equals("PS3_GAME") || name.equals("PS3_DISC.SFB")) found = "ps3";
                    p += rl;
                }
            }
            return found;
        } catch (Exception e) { return ""; }
    }

    static String cnfSystem(String cnf) {
        for (String line : cnf.split("[\r\n]+")) {
            String l = line.trim().toUpperCase(Locale.ROOT).replace(" ", "");
            if (l.startsWith("BOOT2=")) return "ps2";
            if (l.startsWith("BOOT=")) return "psx";
        }
        return "";
    }
}
