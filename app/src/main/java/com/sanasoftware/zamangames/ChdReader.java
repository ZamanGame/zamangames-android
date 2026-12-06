package com.sanasoftware.zamangames;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/** Reads sectors of a CD-ROM CHD (v5) just far enough to identify the system. No libchdr. Supports cdlz, cdzl, cdzs, zlib, lzma, zstd, huff and uncompressed hunks (not flac). */
final class ChdReader {
    private final RandomAccessFile f;
    private final long len;
    private int hunkBytes, unitBytes;
    private long hunkCount;
    private final int[] comp = new int[4];
    private long[] mapOff; private int[] mapLen; private int[] mapType;
    private byte[] cacheData; private int cacheHunk = -1;

    ChdReader(RandomAccessFile f, long len) { this.f = f; this.len = len; }

    static int be32(byte[] b, int o) { return ((b[o] & 255) << 24) | ((b[o + 1] & 255) << 16) | ((b[o + 2] & 255) << 8) | (b[o + 3] & 255); }
    static long be48(byte[] b, int o) { return ((long) (be32(b, o) & 0xffffffffL) << 16) | ((b[o + 4] & 255) << 8) | (b[o + 5] & 255); }

    private static int tag(String s) { return be32(s.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1), 0); }

    boolean open() throws IOException {
        byte[] h = new byte[124]; f.seek(0); f.readFully(h);
        if (!new String(h, 0, 8, java.nio.charset.StandardCharsets.ISO_8859_1).equals("MComprHD") || be32(h, 12) != 5) return false;
        for (int i = 0; i < 4; i++) comp[i] = be32(h, 16 + i * 4);
        long logical = ((long) be32(h, 32) << 32) | (be32(h, 36) & 0xffffffffL);
        long mapoffset = ((long) be32(h, 40) << 32) | (be32(h, 44) & 0xffffffffL);
        hunkBytes = be32(h, 56); unitBytes = be32(h, 60);
        if (hunkBytes <= 0 || hunkBytes > (1 << 22) || unitBytes <= 0 || logical <= 0) return false;
        hunkCount = (logical + hunkBytes - 1) / hunkBytes;
        if (hunkCount > 4_000_000L) return false;
        int n = (int) Math.min(hunkCount, 4096);   // sector 0..~32000 is all we need; the map is read in full only to decode it
        return readMap(mapoffset, (int) hunkCount);
    }

    // --- map ---
    private static final class Bits {
        final byte[] b; int pos, bit;
        Bits(byte[] b, int pos) { this.b = b; this.pos = pos; }
        int peek(int n) { // up to 16 bits, zero padded
            int v = 0;
            int p = pos, bb = bit;
            for (int i = 0; i < n; i++) {
                int x = p < b.length ? (b[p] >> (7 - bb)) & 1 : 0;
                v = (v << 1) | x;
                if (++bb == 8) { bb = 0; p++; }
            }
            return v;
        }
        void skip(int n) { int t = bit + n; pos += t >> 3; bit = t & 7; }
        int read(int n) { int v = peek(n); skip(n); return v; }
    }

    private boolean readMap(long off, int hunks) throws IOException {
        mapOff = new long[hunks]; mapLen = new int[hunks]; mapType = new int[hunks];
        if (comp[0] == 0) { // uncompressed map: 4 byte hunk index per entry
            f.seek(off);
            byte[] m = new byte[hunks * 4]; f.readFully(m);
            for (int i = 0; i < hunks; i++) { mapOff[i] = (be32(m, i * 4) & 0xffffffffL) * hunkBytes; mapLen[i] = hunkBytes; mapType[i] = 4; }
            return true;
        }
        byte[] hd = new byte[16]; f.seek(off); f.readFully(hd);
        int mapBytes = be32(hd, 0);
        if (mapBytes <= 0 || mapBytes > (64 << 20)) return false;
        long firstOffs = be48(hd, 4);
        // layout: len(4) firstoffs(6) crc(2) lengthbits(1) selfbits(1) parentbits(1) unused(1)
        int lengthBits = hd[12] & 255, selfBits = hd[13] & 255;
        byte[] data = new byte[mapBytes]; f.readFully(data);
        Bits br = new Bits(data, 0);
        // huffman: 16 codes, 8 max bits
        int[] nb = new int[16];
        int cur = 0;
        while (cur < 16) {
            int v = br.read(4);
            if (v != 1) nb[cur++] = v;
            else {
                v = br.read(4);
                if (v == 1) nb[cur++] = 1;
                else { int rep = br.read(4) + 3; while (rep-- > 0 && cur < 16) nb[cur++] = v; }
            }
        }
        int[] histo = new int[33];
        for (int i = 0; i < 16; i++) if (nb[i] <= 32) histo[nb[i]]++;
        int curstart = 0;
        for (int c = 32; c > 0; c--) { int next = (curstart + histo[c]) >> 1; histo[c] = curstart; curstart = next; }
        int[] codes = new int[16];
        for (int i = 0; i < 16; i++) if (nb[i] > 0) codes[i] = histo[nb[i]]++;
        // lookup table over 8 bits
        int[] sym = new int[256], slen = new int[256];
        java.util.Arrays.fill(slen, 0);
        for (int i = 0; i < 16; i++) {
            if (nb[i] == 0 || nb[i] > 8) continue;
            int shift = 8 - nb[i];
            int base = codes[i] << shift;
            for (int k = 0; k < (1 << shift); k++) { if (base + k < 256) { sym[base + k] = i; slen[base + k] = nb[i]; } }
        }
        int[] types = new int[hunks];
        int last = 0, rep = 0;
        for (int i = 0; i < hunks; i++) {
            if (rep > 0) { types[i] = last; rep--; continue; }
            int s = dec(br, sym, slen);
            if (s < 0) return false;
            if (s == 7) { types[i] = last; rep = 2 + dec(br, sym, slen); }
            else if (s == 8) { types[i] = last; rep = 2 + 16 + (dec(br, sym, slen) << 4); rep += dec(br, sym, slen); }
            else { types[i] = last = s; }
        }
        long curoff = firstOffs; long lastSelf = 0;
        for (int i = 0; i < hunks; i++) {
            int t = types[i];
            if (t >= 0 && t <= 3) { int l = br.read(lengthBits); mapLen[i] = l; mapOff[i] = curoff; curoff += l; br.read(16); mapType[i] = t; }
            else if (t == 4) { mapLen[i] = hunkBytes; mapOff[i] = curoff; curoff += hunkBytes; br.read(16); mapType[i] = 4; }
            else if (t == 5) { lastSelf = readN(br, selfBits); mapType[i] = 5; mapOff[i] = lastSelf; }
            else if (t == 9) { mapType[i] = 5; mapOff[i] = lastSelf; }
            else if (t == 10) { lastSelf++; mapType[i] = 5; mapOff[i] = lastSelf; }
            else { mapType[i] = 99; } // parent refs not supported
        }
        // resolve self references (hunk number -> same entry)
        for (int i = 0; i < hunks; i++) if (mapType[i] == 5) {
            int tgt = (int) mapOff[i];
            if (tgt < 0 || tgt >= hunks || mapType[tgt] == 5) { mapType[i] = 99; continue; }
            mapType[i] = mapType[tgt]; mapLen[i] = mapLen[tgt]; mapOff[i] = mapOff[tgt];
        }
        return true;
    }
    private static long readN(Bits b, int n) { long v = 0; while (n > 0) { int k = Math.min(n, 16); v = (v << k) | b.read(k); n -= k; } return v; }
    private static int dec(Bits b, int[] sym, int[] slen) {
        int p = b.peek(8);
        int l = slen[p];
        if (l == 0) return -1;
        b.skip(l);
        return sym[p];
    }

    // --- hunks ---
    byte[] hunk(int n) throws IOException {
        if (n == cacheHunk) return cacheData;
        if (n < 0 || n >= mapType.length) throw new IOException("hunk range");
        int t = mapType[n];
        byte[] out = new byte[hunkBytes];
        if (t == 4) {
            f.seek(mapOff[n]); f.readFully(out);
        } else if (t >= 0 && t <= 3) {
            int l = mapLen[n]; if (l <= 0 || l > hunkBytes * 2 || mapOff[n] + l > len) throw new IOException("bad hunk");
            byte[] c = new byte[l]; f.seek(mapOff[n]); f.readFully(c);
            if (comp[t] == tag("cdlz")) cdlz(c, out);
            else if (comp[t] == tag("cdzl")) cdzl(c, out);
            else if (comp[t] == tag("cdzs")) cdzs(c, out);
            else if (comp[t] == tag("zlib")) inflate(c, 0, c.length, out, 0, out.length);
            else if (comp[t] == tag("lzma")) Lzma.decode(c, 0, c.length, out);
            else if (comp[t] == tag("zstd")) { if (Zstd.decompress(c, 0, c.length, out) != out.length) throw new IOException("short zstd"); }
            else if (comp[t] == tag("huff")) huff(c, out);
            else if (comp[t] == tag("flac")) { int e = c[0]; if (e != 'L' && e != 'B') throw new IOException("flac hdr"); Flac.decode(c, 1, c.length - 1, out, e == 'B'); }
            else if (comp[t] == tag("cdfl")) cdfl(c, out);
            else throw new IOException("codec");
        } else throw new IOException("unsupported hunk");
        cacheHunk = n; cacheData = out;
        return out;
    }

    private void cdlz(byte[] c, byte[] out) throws IOException {
        int frames = hunkBytes / 2448;
        int eccBytes = (frames + 7) / 8;
        int hdr = eccBytes + 2;
        int base = ((c[eccBytes] & 255) << 8) | (c[eccBytes + 1] & 255);
        if (base >= 65536 || false) { }
        if (c.length >= 65536) { hdr++; base = ((c[eccBytes] & 255) << 16) | ((c[eccBytes + 1] & 255) << 8) | (c[eccBytes + 2] & 255); }
        byte[] sec = new byte[frames * 2352];
        Lzma.decode(c, hdr, base, sec);
        for (int i = 0; i < frames; i++) System.arraycopy(sec, i * 2352, out, i * 2448, 2352);
        // subcode is not needed
    }
    private void cdzl(byte[] c, byte[] out) throws IOException {
        int frames = hunkBytes / 2448;
        int eccBytes = (frames + 7) / 8;
        int hdr = eccBytes + 2;
        int base = ((c[eccBytes] & 255) << 8) | (c[eccBytes + 1] & 255);
        if (c.length >= 65536) { hdr++; base = ((c[eccBytes] & 255) << 16) | ((c[eccBytes + 1] & 255) << 8) | (c[eccBytes + 2] & 255); }
        byte[] sec = new byte[frames * 2352];
        inflate(c, hdr, base, sec, 0, sec.length);
        for (int i = 0; i < frames; i++) System.arraycopy(sec, i * 2352, out, i * 2448, 2352);
    }
    private void cdzs(byte[] c, byte[] out) throws IOException {
        int frames = hunkBytes / 2448;
        int eccBytes = (frames + 7) / 8;
        int hdr = eccBytes + 2;
        int base = ((c[eccBytes] & 255) << 8) | (c[eccBytes + 1] & 255);
        if (c.length >= 65536) { hdr++; base = ((c[eccBytes] & 255) << 16) | ((c[eccBytes + 1] & 255) << 8) | (c[eccBytes + 2] & 255); }
        byte[] sec = new byte[frames * 2352];
        if (hdr + base > c.length || Zstd.decompress(c, hdr, base, sec) != sec.length) throw new IOException("cdzs");
        for (int i = 0; i < frames; i++) System.arraycopy(sec, i * 2352, out, i * 2448, 2352);
    }

    private void cdfl(byte[] c, byte[] out) throws IOException {
        int frames = hunkBytes / 2448;
        byte[] sec = new byte[frames * 2352];
        Flac.decode(c, 0, c.length, sec, true);
        for (int i = 0; i < frames; i++) System.arraycopy(sec, i * 2352, out, i * 2448, 2352);
    }

    /** CHD "huff" hunk: a canonical 8-bit Huffman code (tree sent with a small 24-symbol code), then hunkBytes symbols. */
    private void huff(byte[] c, byte[] out) throws IOException {
        Bits b = new Bits(c, 0);
        int[] sl = new int[24];
        sl[0] = b.read(3);
        int start = b.read(3) + 1, count = 0;
        for (int i = 1; i < 24; i++) {
            if (i < start || count == 7) sl[i] = 0;
            else { count = b.read(3); sl[i] = count == 7 ? 0 : count; }
        }
        Canon small = new Canon(sl, 24);
        int[] nb = new int[256]; int last = 0;
        for (int i = 0; i < 256; ) {
            int v = small.decode(b);
            if (v < 0) throw new IOException("huff tree");
            if (v != 0) nb[i++] = last = v - 1;
            else {
                int n = b.read(3) + 2;
                if (n == 7 + 2) n += b.read(8);
                for (; n > 0 && i < 256; n--) nb[i++] = last;
            }
        }
        Canon big = new Canon(nb, 256);
        for (int i = 0; i < out.length; i++) { int v = big.decode(b); if (v < 0) throw new IOException("huff data"); out[i] = (byte) v; }
    }

    /** Canonical Huffman code as CHD assigns it: longest codes get the smallest values, symbols in index order inside a length. */
    private static final class Canon {
        final int max; final int[] start = new int[33], cnt = new int[33], off = new int[33], syms;
        Canon(int[] nbits, int n) throws IOException {
            int m = 0; int[] histo = new int[33];
            for (int i = 0; i < n; i++) { if (nbits[i] > 32) throw new IOException("huff len"); histo[nbits[i]]++; if (nbits[i] > m) m = nbits[i]; }
            max = m; histo[0] = 0;
            int cur = 0;
            for (int l = 32; l > 0; l--) { int next = (cur + histo[l]) >> 1; start[l] = cur; cnt[l] = histo[l]; cur = next; }
            int tot = 0; for (int l = 1; l <= 32; l++) { off[l] = tot; tot += cnt[l]; }
            syms = new int[tot]; int[] fill = new int[33];
            for (int i = 0; i < n; i++) if (nbits[i] > 0) syms[off[nbits[i]] + fill[nbits[i]]++] = i;
        }
        int decode(Bits b) {
            int code = 0;
            for (int l = 1; l <= max; l++) {
                code = (code << 1) | b.read(1);
                if (cnt[l] > 0 && code >= start[l] && code - start[l] < cnt[l]) return syms[off[l] + code - start[l]];
            }
            return -1;
        }
    }

    private static void inflate(byte[] in, int off, int len, byte[] out, int ooff, int olen) throws IOException {
        Inflater inf = new Inflater(true);
        try {
            inf.setInput(in, off, len);
            int got = 0;
            while (got < olen) { int r = inf.inflate(out, ooff + got, olen - got); if (r == 0 && (inf.finished() || inf.needsInput())) break; got += r; }
            if (got < olen) throw new IOException("short inflate");
        } catch (DataFormatException e) { throw new IOException(e); } finally { inf.end(); }
    }

    /** 2048 bytes of user data of a CD sector (mode 1 or mode 2 form 1), or null. Also returns raw sector via raw(). */
    byte[] rawSector(int s) throws IOException {
        int per = hunkBytes / 2448; if (per <= 0 || unitBytes != 2448) return null;
        byte[] h = hunk(s / per);
        byte[] r = new byte[2352];
        System.arraycopy(h, (s % per) * 2448, r, 0, 2352);
        return r;
    }
    static byte[] user(byte[] raw) {
        boolean sync = raw[0] == 0 && (raw[1] & 255) == 255 && (raw[10] & 255) == 255 && raw[11] == 0;   // cooked MODE1 (2048 only) has no sync header
        int o = !sync ? 0 : (raw[15] & 255) == 2 ? 24 : 16;
        byte[] d = new byte[2048]; System.arraycopy(raw, o, d, 0, 2048); return d;
    }

    /** Sector access for DiscId: CD images (2448-byte units) or linear 2048-byte DVD style images. */
    DiscId.Src source() {
        return new DiscId.Src() {
            public byte[] user(int lba) throws IOException {
                if (unitBytes == 2448) return ChdReader.user(rawSector(lba));
                long o = (long) lba * 2048; int hn = (int) (o / hunkBytes);
                byte[] h = hunk(hn); byte[] r = new byte[2048];
                System.arraycopy(h, (int) (o % hunkBytes), r, 0, 2048); return r;
            }
            public byte[] head() throws IOException {
                if (unitBytes == 2448) return rawSector(0);
                return hunk(0);
            }
        };
    }
    String identify() { return DiscId.identify(source()); }
    /** True for a DVD style image (no 2448-byte CD sectors). */
    boolean isDvd() { return unitBytes != 2448; }
    long logicalBytes() { return hunkCount * hunkBytes; }
    static String cnfSystem(String cnf) { return DiscId.cnfSystem(cnf); }
    private static int le32(byte[] b, int o) { return (b[o] & 255) | ((b[o + 1] & 255) << 8) | ((b[o + 2] & 255) << 16) | ((b[o + 3] & 255) << 24); }
    private static String ascii(byte[] b, int o, int n) {
        if (o < 0 || o + n > b.length) n = Math.max(0, b.length - o);
        return new String(b, o, n, java.nio.charset.StandardCharsets.ISO_8859_1);
    }
}
