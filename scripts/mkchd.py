#!/usr/bin/env python3
"""Test-only CHD v5 writer (cdlz, fixed 4-bit huffman map). Usage: mkchd.py out.chd kind(ps2|psx|saturn|plain)"""
import sys, struct, lzma, zlib
kind = sys.argv[2]; out = sys.argv[1]
def sector(n, data=b''):
    h = b'\x00' + b'\xff' * 10 + b'\x00' + b'\x00\x02\x00' [:0] + bytes([0, 2, 0, 1])
    body = (data + bytes(2048))[:2048]
    return h + body + bytes(288)
secs = [sector(i) for i in range(48)]
if kind == 'saturn':
    secs[0] = secs[0][:16] + b'SEGA SEGASATURN ' + secs[0][32:]
elif kind != 'plain':
    pvd = b'\x01CD001\x01' + bytes(149) + struct.pack('<I', 18) + struct.pack('>I', 18) + bytes(0)
    pvd = bytearray(bytes(2048)); pvd[0:7] = b'\x01CD001\x01'
    root = bytearray(34); root[0] = 34; root[2:6] = struct.pack('<I', 18); root[10:14] = struct.pack('<I', 2048); root[25] = 2; root[32] = 1
    pvd[156:190] = root
    secs[16] = sector(16, bytes(pvd))
    nm = b'SYSTEM.CNF;1'
    rec = bytearray(33 + len(nm)); rec[0] = len(rec) + (len(rec) & 1); rec[2:6] = struct.pack('<I', 20); rec[10:14] = struct.pack('<I', 60); rec[32] = len(nm); rec[33:33 + len(nm)] = nm
    rec += bytes(rec[0] - len(rec))
    secs[18] = sector(18, bytes(rec))
    cnf = (b'BOOT2 = cdrom0:\\SLUS_200.62;1\r\nVER = 1.00\r\n' if kind == 'ps2' else b'BOOT = cdrom:\\SLUS_000.67;1\r\nTCB = 4\r\n')
    secs[20] = sector(20, cnf)
FR = 8
while len(secs) % FR: secs.append(sector(0))
hunks = []
for i in range(0, len(secs), FR):
    raw = b''.join(s[:2352] for s in secs[i:i + FR])
    c = lzma.compress(raw, format=lzma.FORMAT_RAW, filters=[{'id': lzma.FILTER_LZMA1, 'dict_size': 1 << 20, 'lc': 3, 'lp': 0, 'pb': 2}])
    sub = zlib.compressobj(9, zlib.DEFLATED, -15); sc = sub.compress(bytes(96 * FR)) + sub.flush()
    hunks.append(bytes([0]) + struct.pack('>H', len(c)) + c + sc)
hb = 2448 * FR; n = len(hunks)
# map: 4-bit fixed huffman; tree: 16 entries of nb=4
bits = ''.join(format(4, '04b') for _ in range(16))
bits += ''.join('0000' for _ in range(n))        # type 0 for every hunk
for h in hunks: bits += format(len(h), '016b') + '0' * 16
bits += '0' * (-len(bits) % 8)
mapbytes = int(bits, 2).to_bytes(len(bits) // 8, 'big')
mapoff = 124
firstoffs = mapoff + 16 + len(mapbytes)
maphdr = struct.pack('>I', len(mapbytes)) + firstoffs.to_bytes(6, 'big') + b'\0\0' + bytes([16, 0, 0, 0])
meta_off = firstoffs + sum(len(h) for h in hunks)
hdr = b'MComprHD' + struct.pack('>II', 124, 5) + b'cdlz' + bytes(12) + struct.pack('>QQQ', len(secs) * 2448, mapoff, meta_off) + struct.pack('>II', hb, 2448) + bytes(20 + 20 + 0)
hdr = hdr.ljust(124, b'\0')
meta = b'CHT2' + struct.pack('>I', (0x01 << 24) | 10) + struct.pack('>Q', 0) + b'TRACK:1\0\0\0'
open(out, 'wb').write(hdr + maphdr + mapbytes + b''.join(hunks) + meta)
