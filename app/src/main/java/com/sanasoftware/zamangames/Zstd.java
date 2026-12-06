package com.sanasoftware.zamangames;

import java.io.IOException;

/** Small Zstandard frame decoder (RFC 8878), buffer to buffer, no dictionary. Used only to read CHD hunks (cdzs, zstd) while identifying a disc. */
final class Zstd {
    private Zstd() { }

    private static final int[] LL_BASE = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 18, 20, 22, 24, 28, 32, 40, 48, 64, 128, 256, 512, 1024, 2048, 4096, 8192, 16384, 32768, 65536};
    private static final int[] LL_BITS = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 3, 3, 4, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};
    private static final int[] ML_BASE = {3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32, 33, 34, 35, 37, 39, 41, 43, 47, 51, 59, 67, 83, 99, 131, 259, 515, 1027, 2051, 4099, 8195, 16387, 32771, 65539};
    private static final int[] ML_BITS = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 3, 3, 4, 4, 5, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};
    private static final int[] LL_DEF = {4, 3, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 1, 1, 1, 2, 2, 2, 2, 2, 2, 2, 2, 2, 3, 2, 1, 1, 1, 1, 1, -1, -1, -1, -1};
    private static final int[] ML_DEF = {1, 4, 3, 2, 2, 2, 2, 2, 2, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, -1, -1, -1, -1, -1, -1, -1};
    private static final int[] OF_DEF = {1, 1, 1, 1, 1, 1, 2, 2, 2, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, -1, -1, -1, -1, -1};

    /** One FSE decoding table. */
    private static final class Fse {
        int al; int[] sym, nb, base;
    }

    /** Backward bit reader: the last byte holds a 1 marker bit, bits are taken from the end. Reading past the start yields zeros and sets over. */
    private static final class Back {
        final byte[] b; final int start; long avail; boolean over;
        Back(byte[] b, int start, int end) throws IOException {
            this.b = b; this.start = start;
            if (end <= start) throw new IOException("zstd: empty stream");
            int last = b[end - 1] & 255;
            if (last == 0) throw new IOException("zstd: no marker");
            int h = 31 - Integer.numberOfLeadingZeros(last);
            avail = (long) (end - 1 - start) * 8 + h;
            this.end = end;
        }
        final int end;
        int bit(long i) { return (b[start + (int) (i >> 3)] >> (int) (i & 7)) & 1; }
        int read(int n) {
            if (n == 0) return 0;
            int v = 0;
            for (int i = 0; i < n; i++) {
                long p = avail - 1 - i;
                v = (v << 1) | (p >= 0 ? bit(p) : 0);
            }
            if (avail < n) { over = true; avail = 0; } else avail -= n;
            return v;
        }
        int peek(int n) {
            int v = 0;
            for (int i = 0; i < n; i++) { long p = avail - 1 - i; v = (v << 1) | (p >= 0 ? bit(p) : 0); }
            return v;
        }
        void skip(int n) { if (avail < n) { over = true; avail = 0; } else avail -= n; }
    }

    /** Forward little-endian bit reader. */
    private static final class Fwd {
        final byte[] b; final int end; long pos; // bit position
        Fwd(byte[] b, int start, int end) { this.b = b; this.end = end; this.pos = (long) start * 8; }
        int peek(int n) {
            int v = 0;
            for (int i = 0; i < n; i++) {
                long p = pos + i; int bi = (int) (p >> 3);
                int x = bi < end ? (b[bi] >> (int) (p & 7)) & 1 : 0;
                v |= x << i;
            }
            return v;
        }
        void skip(int n) { pos += n; }
        int read(int n) { int v = peek(n); pos += n; return v; }
        int bytePos() { return (int) ((pos + 7) >> 3); }
    }

    private static int highBit(int v) { return 31 - Integer.numberOfLeadingZeros(v); }

    private static Fse build(int[] norm, int n, int al) throws IOException {
        int size = 1 << al;
        Fse t = new Fse(); t.al = al; t.sym = new int[size]; t.nb = new int[size]; t.base = new int[size];
        int[] next = new int[n];
        int high = size - 1;
        for (int s = 0; s < n; s++) {
            if (norm[s] == -1) { t.sym[high--] = s; next[s] = 1; } else next[s] = norm[s];
        }
        int step = (size >> 1) + (size >> 3) + 3, mask = size - 1, pos = 0;
        for (int s = 0; s < n; s++) {
            for (int i = 0; i < norm[s]; i++) {
                t.sym[pos] = s;
                do { pos = (pos + step) & mask; } while (pos > high);
            }
        }
        if (pos != 0) throw new IOException("zstd: bad fse table");
        for (int u = 0; u < size; u++) {
            int s = t.sym[u]; int ns = next[s]++;
            int nb = al - highBit(ns);
            t.nb[u] = nb; t.base[u] = (ns << nb) - size;
        }
        return t;
    }

    /** Reads a normalized count header from the forward stream. Returns the table. */
    private static Fse readTable(Fwd r, int maxSym, int maxAl) throws IOException {
        int al = r.read(4) + 5;
        if (al > maxAl) throw new IOException("zstd: accuracy");
        int[] norm = new int[maxSym + 1];
        int remaining = (1 << al) + 1, threshold = 1 << al, nbBits = al + 1, sym = 0;
        boolean prev0 = false;
        while (remaining > 1 && sym <= maxSym) {
            if (prev0) {
                int n0 = sym;
                while ((r.peek(16)) == 0xFFFF) { n0 += 24; r.skip(16); }
                int v;
                while (((v = r.peek(2)) & 3) == 3) { n0 += 3; r.skip(2); }
                n0 += v & 3; r.skip(2);
                if (n0 > maxSym + 1) throw new IOException("zstd: fse zeros");
                while (sym < n0) norm[sym++] = 0;
                if (sym > maxSym) break;
            }
            int max = (2 * threshold - 1) - remaining;
            int v = r.peek(nbBits), count;
            if ((v & (threshold - 1)) < max) { count = v & (threshold - 1); r.skip(nbBits - 1); }
            else { count = v & (2 * threshold - 1); if (count >= threshold) count -= max; r.skip(nbBits); }
            count--;
            remaining -= count < 0 ? -count : count;
            norm[sym++] = count;
            prev0 = count == 0;
            while (remaining < threshold) { nbBits--; threshold >>= 1; }
        }
        if (remaining != 1) throw new IOException("zstd: fse counts");
        return build(norm, sym, al);
    }

    private static Fse rle(int symbol) {
        Fse t = new Fse(); t.al = 0; t.sym = new int[]{symbol}; t.nb = new int[]{0}; t.base = new int[]{0};
        return t;
    }

    /** Huffman table: decode by maxBits-wide lookup. */
    private static final class Huf { int maxBits; int[] sym, nb; }

    private static Huf readHuffTable(byte[] src, int[] pos, int end) throws IOException {
        int p = pos[0];
        int hb = src[p++] & 255;
        int[] w = new int[256];
        int n;
        if (hb >= 128) {
            n = hb - 127;
            int bytes = (n + 1) / 2;
            if (p + bytes > end) throw new IOException("zstd: huff header");
            for (int i = 0; i < n; i++) { int by = src[p + i / 2] & 255; w[i] = (i % 2 == 0) ? (by >> 4) : (by & 15); }
            p += bytes;
        } else {
            int comp = hb;
            if (p + comp > end || comp == 0) throw new IOException("zstd: huff fse size");
            Fwd f = new Fwd(src, p, p + comp);
            Fse t = readTable(f, 15, 6);
            int bp = f.bytePos();
            Back br = new Back(src, bp, p + comp);
            int s1 = br.read(t.al), s2 = br.read(t.al);
            n = 0;
            while (true) {
                if (n >= 255) throw new IOException("zstd: too many weights");
                w[n++] = t.sym[s1];
                s1 = t.base[s1] + br.read(t.nb[s1]);
                if (br.over) { w[n++] = t.sym[s2]; break; }
                if (n >= 255) throw new IOException("zstd: too many weights");
                w[n++] = t.sym[s2];
                s2 = t.base[s2] + br.read(t.nb[s2]);
                if (br.over) { w[n++] = t.sym[s1]; break; }
            }
            p += comp;
        }
        long total = 0;
        for (int i = 0; i < n; i++) if (w[i] > 0) total += 1L << (w[i] - 1);
        if (total == 0) throw new IOException("zstd: no weights");
        int maxBits = highBit((int) total) + 1;
        long rest = (1L << maxBits) - total;
        if (rest <= 0 || (rest & (rest - 1)) != 0 || maxBits > 11) throw new IOException("zstd: weights");
        w[n++] = highBit((int) rest) + 1;
        Huf h = new Huf(); h.maxBits = maxBits; h.sym = new int[1 << maxBits]; h.nb = new int[1 << maxBits];
        int idx = 0;
        for (int wt = 1; wt <= maxBits; wt++) {
            int span = 1 << (wt - 1);
            for (int s = 0; s < n; s++) if (w[s] == wt) {
                for (int k = 0; k < span; k++) { if (idx >= h.sym.length) throw new IOException("zstd: huff overflow"); h.sym[idx] = s; h.nb[idx] = maxBits + 1 - wt; idx++; }
            }
        }
        if (idx != h.sym.length) throw new IOException("zstd: huff fill");
        pos[0] = p;
        return h;
    }

    private static void huffStream(Huf h, byte[] src, int start, int end, byte[] out, int o, int count) throws IOException {
        Back b = new Back(src, start, end);
        for (int i = 0; i < count; i++) {
            int e = b.peek(h.maxBits);
            out[o + i] = (byte) h.sym[e];
            b.skip(h.nb[e]);
        }
    }

    // decoding state kept across blocks of one frame
    private static final class State { Huf huf; Fse ll, of, ml; int r0 = 1, r1 = 4, r2 = 8; }

    /** Decompresses one frame from src[off, off+len) into dst. Returns the number of bytes written. */
    static int decompress(byte[] src, int off, int len, byte[] dst) throws IOException {
        int end = off + len, p = off;
        if (len < 6 || (src[p] & 255) != 0x28 || (src[p + 1] & 255) != 0xB5 || (src[p + 2] & 255) != 0x2F || (src[p + 3] & 255) != 0xFD) throw new IOException("zstd: magic");
        p += 4;
        int fd = src[p++] & 255;
        int fcsFlag = fd >> 6, single = (fd >> 5) & 1, dictFlag = fd & 3, checksum = (fd >> 2) & 1;
        if (single == 0) p++;
        if (dictFlag != 0) throw new IOException("zstd: dictionary");
        int fcsBytes = fcsFlag == 0 ? (single == 1 ? 1 : 0) : (1 << fcsFlag);
        p += fcsBytes;
        State st = new State();
        int o = 0;
        boolean last = false;
        while (!last) {
            if (p + 3 > end) throw new IOException("zstd: truncated");
            int bh = (src[p] & 255) | ((src[p + 1] & 255) << 8) | ((src[p + 2] & 255) << 16); p += 3;
            last = (bh & 1) != 0; int type = (bh >> 1) & 3, size = bh >>> 3;
            if (type == 0) {
                if (p + size > end || o + size > dst.length) throw new IOException("zstd: raw block");
                System.arraycopy(src, p, dst, o, size); o += size; p += size;
            } else if (type == 1) {
                if (p + 1 > end || o + size > dst.length) throw new IOException("zstd: rle block");
                java.util.Arrays.fill(dst, o, o + size, src[p]); o += size; p += 1;
            } else if (type == 2) {
                if (p + size > end) throw new IOException("zstd: block size");
                o = block(st, src, p, p + size, dst, o);
                p += size;
            } else throw new IOException("zstd: block type");
        }
        return o;
    }

    private static int block(State st, byte[] src, int p, int end, byte[] dst, int o) throws IOException {
        // literals
        int b0 = src[p] & 255; int ltype = b0 & 3, sf = (b0 >> 2) & 3;
        byte[] lit; int litLen;
        if (ltype == 0 || ltype == 1) {
            int regen, hdr;
            if (sf == 0 || sf == 2) { regen = b0 >> 3; hdr = 1; }
            else if (sf == 1) { regen = (b0 >> 4) | ((src[p + 1] & 255) << 4); hdr = 2; }
            else { regen = (b0 >> 4) | ((src[p + 1] & 255) << 4) | ((src[p + 2] & 255) << 12); hdr = 3; }
            p += hdr;
            lit = new byte[regen]; litLen = regen;
            if (ltype == 0) { if (p + regen > end) throw new IOException("zstd: raw lit"); System.arraycopy(src, p, lit, 0, regen); p += regen; }
            else { java.util.Arrays.fill(lit, src[p]); p += 1; }
        } else {
            int regen, comp, hdr, streams;
            int v = (src[p] & 255) | ((src[p + 1] & 255) << 8) | ((src[p + 2] & 255) << 16);
            if (sf == 0) { regen = (v >> 4) & 1023; comp = (v >> 14) & 1023; hdr = 3; streams = 1; }
            else if (sf == 1) { regen = (v >> 4) & 1023; comp = (v >> 14) & 1023; hdr = 3; streams = 4; }
            else if (sf == 2) { v |= (src[p + 3] & 255) << 24; regen = (v >> 4) & 16383; comp = (v >>> 18) & 16383; hdr = 4; streams = 4; }
            else { long vv = (v & 0xffffffL) | ((long) (src[p + 3] & 255) << 24) | ((long) (src[p + 4] & 255) << 32); regen = (int) ((vv >> 4) & 262143); comp = (int) ((vv >> 22) & 262143); hdr = 5; streams = 4; }
            p += hdr;
            int litEnd = p + comp;
            if (litEnd > end) throw new IOException("zstd: lit size");
            if (ltype == 2) { int[] pp = {p}; st.huf = readHuffTable(src, pp, litEnd); p = pp[0]; }
            else if (st.huf == null) throw new IOException("zstd: treeless without table");
            lit = new byte[regen]; litLen = regen;
            if (streams == 1) huffStream(st.huf, src, p, litEnd, lit, 0, regen);
            else {
                if (p + 6 > litEnd) throw new IOException("zstd: jump table");
                int s1 = (src[p] & 255) | ((src[p + 1] & 255) << 8), s2 = (src[p + 2] & 255) | ((src[p + 3] & 255) << 8), s3 = (src[p + 4] & 255) | ((src[p + 5] & 255) << 8);
                int q = p + 6; int per = (regen + 3) / 4;
                int[] sz = {s1, s2, s3, litEnd - q - s1 - s2 - s3};
                if (sz[3] <= 0) throw new IOException("zstd: stream sizes");
                int[] cnt = {per, per, per, regen - 3 * per};
                if (cnt[3] < 0) throw new IOException("zstd: stream counts");
                int lo = 0;
                for (int i = 0; i < 4; i++) { huffStream(st.huf, src, q, q + sz[i], lit, lo, cnt[i]); q += sz[i]; lo += cnt[i]; }
            }
            p = litEnd;
        }
        // sequences
        if (p >= end) { if (o + litLen > dst.length) throw new IOException("zstd: out"); System.arraycopy(lit, 0, dst, o, litLen); return o + litLen; }
        int nb0 = src[p++] & 255; int nseq;
        if (nb0 == 0) nseq = 0;
        else if (nb0 < 128) nseq = nb0;
        else if (nb0 < 255) { nseq = ((nb0 - 128) << 8) + (src[p++] & 255); }
        else { nseq = (src[p] & 255) + ((src[p + 1] & 255) << 8) + 0x7F00; p += 2; }
        if (nseq == 0) { if (o + litLen > dst.length) throw new IOException("zstd: out"); System.arraycopy(lit, 0, dst, o, litLen); return o + litLen; }
        int modes = src[p++] & 255;
        int mLL = modes >> 6, mOF = (modes >> 4) & 3, mML = (modes >> 2) & 3;
        Fwd fr = new Fwd(src, p, end);
        st.ll = seqTable(mLL, st.ll, fr, src, 35, 9, LL_DEF, 6);
        st.of = seqTable(mOF, st.of, fr, src, 31, 8, OF_DEF, 5);
        st.ml = seqTable(mML, st.ml, fr, src, 52, 9, ML_DEF, 6);
        p = fr.bytePos();
        Back br = new Back(src, p, end);
        int sLL = br.read(st.ll.al), sOF = br.read(st.of.al), sML = br.read(st.ml.al);
        int lp = 0;
        for (int i = 0; i < nseq; i++) {
            int ofc = st.of.sym[sOF], mlc = st.ml.sym[sML], llc = st.ll.sym[sLL];
            if (ofc > 31 || mlc > 52 || llc > 35) throw new IOException("zstd: seq code");
            long offv = (1L << ofc) + br.read(ofc);
            int ml = ML_BASE[mlc] + br.read(ML_BITS[mlc]);
            int ll = LL_BASE[llc] + br.read(LL_BITS[llc]);
            int off;
            if (offv > 3) { off = (int) (offv - 3); st.r2 = st.r1; st.r1 = st.r0; st.r0 = off; }
            else {
                int idx = (int) offv - 1 + (ll == 0 ? 1 : 0);
                if (idx == 0) off = st.r0;
                else if (idx == 1) { off = st.r1; st.r1 = st.r0; st.r0 = off; }
                else if (idx == 2) { off = st.r2; st.r2 = st.r1; st.r1 = st.r0; st.r0 = off; }
                else { off = st.r0 - 1; st.r2 = st.r1; st.r1 = st.r0; st.r0 = off; }
            }
            if (off <= 0) throw new IOException("zstd: offset");
            if (lp + ll > litLen || o + ll + ml > dst.length) throw new IOException("zstd: seq bounds");
            System.arraycopy(lit, lp, dst, o, ll); lp += ll; o += ll;
            if (off > o) throw new IOException("zstd: offset beyond start");
            for (int k = 0; k < ml; k++) { dst[o] = dst[o - off]; o++; }
            if (i < nseq - 1) {
                sLL = st.ll.base[sLL] + br.read(st.ll.nb[sLL]);
                sML = st.ml.base[sML] + br.read(st.ml.nb[sML]);
                sOF = st.of.base[sOF] + br.read(st.of.nb[sOF]);
            }
        }
        int rest = litLen - lp;
        if (o + rest > dst.length) throw new IOException("zstd: out");
        System.arraycopy(lit, lp, dst, o, rest);
        return o + rest;
    }

    private static Fse seqTable(int mode, Fse prev, Fwd fr, byte[] src, int maxSym, int maxAl, int[] def, int defAl) throws IOException {
        if (mode == 0) return build(def, def.length, defAl);
        if (mode == 1) { int b = fr.read(8); return rle(b); }
        if (mode == 3) { if (prev == null) throw new IOException("zstd: repeat without table"); return prev; }
        Fse t = readTable(fr, maxSym, maxAl);
        fr.pos = (long) fr.bytePos() * 8;
        return t;
    }
}
