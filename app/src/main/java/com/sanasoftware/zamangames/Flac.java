package com.sanasoftware.zamangames;

import java.io.IOException;

/** Minimal FLAC frame decoder (16-bit stereo) for CHD "flac" and "cdfl" hunks. Raw frames, no stream header. */
final class Flac {
    private Flac() { }

    private static final class Br {
        final byte[] b; final int end; long pos;
        Br(byte[] b, int off, int end) { this.b = b; this.end = end; this.pos = (long) off * 8; }
        int bit() throws IOException {
            int bi = (int) (pos >> 3); if (bi >= end) throw new IOException("flac: eof");
            int v = (b[bi] >> (7 - (int) (pos & 7))) & 1; pos++; return v;
        }
        long u(int n) throws IOException { long v = 0; for (int i = 0; i < n; i++) v = (v << 1) | bit(); return v; }
        int s(int n) throws IOException { if (n == 0) return 0; long v = u(n); return (int) ((v << (64 - n)) >> (64 - n)); }
        void align() { pos = (pos + 7) & ~7L; }
        boolean more() { return (pos >> 3) < end; }
    }

    /** Decodes frames until out.length / 4 stereo samples are written. bigEndianOut picks the byte order of each 16-bit sample. */
    static void decode(byte[] src, int off, int len, byte[] out, boolean bigEndianOut) throws IOException {
        Br r = new Br(src, off, off + len);
        int total = out.length / 4, done = 0;
        while (done < total) {
            if (!r.more()) throw new IOException("flac: short");
            long sync = r.u(14);
            if (sync != 0x3FFE) throw new IOException("flac: sync");
            r.u(2);
            int bsCode = (int) r.u(4), srCode = (int) r.u(4), chAsg = (int) r.u(4), ssCode = (int) r.u(3); r.u(1);
            int first = (int) r.u(8);
            int extra = first < 0x80 ? 0 : first < 0xE0 ? 1 : first < 0xF0 ? 2 : first < 0xF8 ? 3 : first < 0xFC ? 4 : first < 0xFE ? 5 : 6;
            for (int i = 0; i < extra; i++) r.u(8);
            int bs;
            if (bsCode == 1) bs = 192; else if (bsCode >= 2 && bsCode <= 5) bs = 576 << (bsCode - 2);
            else if (bsCode == 6) bs = (int) r.u(8) + 1; else if (bsCode == 7) bs = (int) r.u(16) + 1;
            else if (bsCode >= 8) bs = 256 << (bsCode - 8); else throw new IOException("flac: block size");
            if (srCode == 12) r.u(8); else if (srCode == 13 || srCode == 14) r.u(16);
            r.u(8); // crc8
            int bps = ssCode == 1 ? 8 : ssCode == 2 ? 12 : ssCode == 4 ? 16 : ssCode == 5 ? 20 : ssCode == 6 ? 24 : 16;
            if (bps != 16) throw new IOException("flac: not 16 bit");
            if (chAsg != 1 && chAsg != 8 && chAsg != 9 && chAsg != 10) throw new IOException("flac: channels");
            int[][] ch = new int[2][bs];
            for (int c = 0; c < 2; c++) {
                int bits = bps + ((chAsg == 8 && c == 1) || (chAsg == 9 && c == 0) || (chAsg == 10 && c == 1) ? 1 : 0);
                subframe(r, ch[c], bs, bits);
            }
            r.align(); r.u(16);
            if (chAsg == 8) { for (int i = 0; i < bs; i++) ch[1][i] = ch[0][i] - ch[1][i]; }
            else if (chAsg == 9) { for (int i = 0; i < bs; i++) ch[0][i] = ch[0][i] + ch[1][i]; }
            else if (chAsg == 10) {
                for (int i = 0; i < bs; i++) { int mid = ch[0][i], side = ch[1][i]; mid = (mid << 1) | (side & 1); ch[0][i] = (mid + side) >> 1; ch[1][i] = (mid - side) >> 1; }
            }
            for (int i = 0; i < bs && done < total; i++, done++) {
                for (int c = 0; c < 2; c++) {
                    int v = ch[c][i]; int o = done * 4 + c * 2;
                    if (bigEndianOut) { out[o] = (byte) (v >> 8); out[o + 1] = (byte) v; } else { out[o] = (byte) v; out[o + 1] = (byte) (v >> 8); }
                }
            }
        }
    }

    private static void subframe(Br r, int[] s, int n, int bits) throws IOException {
        if (r.bit() != 0) throw new IOException("flac: subframe pad");
        int type = (int) r.u(6);
        int wasted = 0;
        if (r.bit() == 1) { wasted = 1; while (r.bit() == 0) wasted++; }
        int b = bits - wasted;
        if (type == 0) { int v = r.s(b); for (int i = 0; i < n; i++) s[i] = v; }
        else if (type == 1) { for (int i = 0; i < n; i++) s[i] = r.s(b); }
        else if (type >= 8 && type <= 12) {
            int order = type - 8;
            for (int i = 0; i < order; i++) s[i] = r.s(b);
            residual(r, s, n, order);
            for (int i = order; i < n; i++) {
                long p;
                switch (order) {
                    case 0: p = 0; break;
                    case 1: p = s[i - 1]; break;
                    case 2: p = 2L * s[i - 1] - s[i - 2]; break;
                    case 3: p = 3L * s[i - 1] - 3L * s[i - 2] + s[i - 3]; break;
                    default: p = 4L * s[i - 1] - 6L * s[i - 2] + 4L * s[i - 3] - s[i - 4];
                }
                s[i] = (int) (s[i] + p);
            }
        } else if (type >= 32) {
            int order = (type & 31) + 1;
            for (int i = 0; i < order; i++) s[i] = r.s(b);
            int prec = (int) r.u(4) + 1; if (prec == 16) throw new IOException("flac: precision");
            int shift = r.s(5); if (shift < 0) throw new IOException("flac: shift");
            int[] co = new int[order];
            for (int i = 0; i < order; i++) co[i] = r.s(prec);
            residual(r, s, n, order);
            for (int i = order; i < n; i++) {
                long sum = 0; for (int j = 0; j < order; j++) sum += (long) co[j] * s[i - 1 - j];
                s[i] = (int) (s[i] + (sum >> shift));
            }
        } else throw new IOException("flac: subframe type");
        if (wasted > 0) for (int i = 0; i < n; i++) s[i] <<= wasted;
    }

    private static void residual(Br r, int[] s, int n, int order) throws IOException {
        int method = (int) r.u(2); if (method > 1) throw new IOException("flac: residual method");
        int po = (int) r.u(4), parts = 1 << po, pbits = method == 0 ? 4 : 5, esc = method == 0 ? 15 : 31;
        int idx = order;
        for (int p = 0; p < parts; p++) {
            int cnt = (n >> po) - (p == 0 ? order : 0);
            int k = (int) r.u(pbits);
            if (k == esc) { int bb = (int) r.u(5); for (int i = 0; i < cnt; i++) s[idx++] = r.s(bb); }
            else for (int i = 0; i < cnt; i++) {
                int q = 0; while (r.bit() == 0) { q++; if (q > 1 << 20) throw new IOException("flac: rice"); }
                long u = ((long) q << k) | (k == 0 ? 0 : r.u(k));
                s[idx++] = (int) ((u >> 1) ^ -(u & 1));
            }
        }
    }
}
