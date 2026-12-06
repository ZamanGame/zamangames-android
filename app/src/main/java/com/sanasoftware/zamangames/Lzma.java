package com.sanasoftware.zamangames;

import java.io.IOException;

/** Raw LZMA1 decoder (no header, props lc=3 lp=0 pb=2, output size known). Port of the reference algorithm. */
final class Lzma {
    private final byte[] in; private int ip; private final int end;
    private int range = -1, code = 0;
    private final short[] probs;
    private static final int LC = 3, LP = 0, PB = 2;

    private Lzma(byte[] in, int off, int len) {
        this.in = in; this.ip = off; this.end = off + len;
        probs = new short[1852 + (0x300 << (LC + LP))];
        java.util.Arrays.fill(probs, (short) 1024);
        ip++; // first byte is always 0
        for (int i = 0; i < 4; i++) code = (code << 8) | next();
    }
    private int next() { return ip < end ? in[ip++] & 255 : 0; }
    private void norm() { if ((range & 0xFF000000) == 0) { range <<= 8; code = (code << 8) | next(); } }
    private int bit(int i) {
        norm();
        int p = probs[i] & 0xFFFF;
        int bound = (range >>> 11) * p;
        if (Integer.compareUnsigned(code, bound) < 0) { range = bound; probs[i] = (short) (p + ((2048 - p) >>> 5)); return 0; }
        range -= bound; code -= bound; probs[i] = (short) (p - (p >>> 5)); return 1;
    }
    private int direct(int n) {
        int r = 0;
        for (int i = 0; i < n; i++) {
            norm();
            range >>>= 1;
            code -= range;
            int t = 0 - (code >>> 31);
            code += range & t;
            r = (r << 1) + (t + 1);
        }
        return r;
    }
    private int tree(int base, int bits) { int m = 1; for (int i = 0; i < bits; i++) m = (m << 1) + bit(base + m); return m - (1 << bits); }
    private int rtree(int base, int bits) { int m = 1, s = 0; for (int i = 0; i < bits; i++) { int b = bit(base + m); m = (m << 1) + b; s |= b << i; } return s; }

    // offsets
    private static final int IS_MATCH = 0, IS_REP = 192, IS_REP_G0 = 204, IS_REP_G1 = 216, IS_REP_G2 = 228, IS_REP0_LONG = 240,
        POS_SLOT = 432, SPEC_POS = 688, ALIGN = 808, LEN = 824, REP_LEN = 1338, LITERAL = 1852;
    // len coder layout: choice 0, choice2 1, low 2 (16 pos states * 8), mid 130 (16*8), high 258 (256)
    private int len(int base, int ps) {
        if (bit(base) == 0) return tree(base + 2 + (ps << 3), 3);
        if (bit(base + 1) == 0) return 8 + tree(base + 130 + (ps << 3), 3);
        return 16 + tree(base + 258, 8);
    }

    static void decode(byte[] src, int off, int len, byte[] out) throws IOException {
        Lzma d = new Lzma(src, off, len);
        int state = 0, rep0 = 0, rep1 = 0, rep2 = 0, rep3 = 0, pos = 0;
        int pbMask = (1 << PB) - 1;
        while (pos < out.length) {
            int ps = pos & pbMask;
            if (d.bit(IS_MATCH + (state << 4) + ps) == 0) {
                int prev = pos > 0 ? out[pos - 1] & 255 : 0;
                int lit = LITERAL + 0x300 * (prev >> (8 - LC));
                int sym = 1;
                if (state >= 7) {
                    int mb = out[pos - rep0 - 1] & 255;
                    while (sym < 0x100) {
                        int mbit = (mb >> 7) & 1; mb <<= 1;
                        int b = d.bit(lit + ((1 + mbit) << 8) + sym);
                        sym = (sym << 1) | b;
                        if (mbit != b) break;
                    }
                }
                while (sym < 0x100) sym = (sym << 1) | d.bit(lit + sym);
                out[pos++] = (byte) sym;
                state = state < 4 ? 0 : state < 10 ? state - 3 : state - 6;
                continue;
            }
            int l;
            if (d.bit(IS_REP + state) == 0) {
                rep3 = rep2; rep2 = rep1; rep1 = rep0;
                l = d.len(LEN, ps);
                state = state < 7 ? 7 : 10;
                int lenState = Math.min(l, 3);
                int slot = d.tree(POS_SLOT + (lenState << 6), 6);
                if (slot < 4) rep0 = slot;
                else {
                    int nd = (slot >> 1) - 1;
                    rep0 = (2 | (slot & 1)) << nd;
                    if (slot < 14) rep0 += d.rtree(SPEC_POS + rep0 - slot, nd);
                    else { rep0 += d.direct(nd - 4) << 4; rep0 += d.rtree(ALIGN, 4); }
                }
                if (rep0 == -1) break;
            } else {
                if (pos == 0) throw new IOException("lzma");
                if (d.bit(IS_REP_G0 + state) == 0) {
                    if (d.bit(IS_REP0_LONG + (state << 4) + ps) == 0) {
                        state = state < 7 ? 9 : 11;
                        out[pos] = out[pos - rep0 - 1]; pos++;
                        continue;
                    }
                } else {
                    int dist;
                    if (d.bit(IS_REP_G1 + state) == 0) dist = rep1;
                    else {
                        if (d.bit(IS_REP_G2 + state) == 0) dist = rep2;
                        else { dist = rep3; rep3 = rep2; }
                        rep2 = rep1;
                    }
                    rep1 = rep0; rep0 = dist;
                }
                l = d.len(REP_LEN, ps);
                state = state < 7 ? 8 : 11;
            }
            l += 2;
            if (rep0 >= pos || rep0 < 0) throw new IOException("lzma dist");
            for (int i = 0; i < l && pos < out.length; i++, pos++) out[pos] = out[pos - rep0 - 1];
        }
        if (pos < out.length) throw new IOException("lzma short at " + pos + " of " + out.length + " rep0=" + rep0 + " state=" + state);
    }
}
