#!/usr/bin/env python3
"""Walk a TF3 GE display list in a lab RAM dump and list every draw with its screen box.

Research tool for separate test states only. Follows JUMP/CALL/RET, tracks BASE, VADDR, IADDR,
VTYPE, world/view/projection matrices, viewport/offset and the texture, decodes the vertex
positions and prints per PRIM: list address, segment, projection kind, texture, screen box.
"""
import argparse
import struct
from pathlib import Path

PSP = 0x08000000


def f24(arg):
    return struct.unpack('<f', struct.pack('<I', (arg & 0xFFFFFF) << 8))[0]


def mul4(m, v):  # m column-major 4x4 (16 floats), v 4-vector
    return [sum(m[c * 4 + r] * v[c] for c in range(4)) for r in range(4)]


class Walker:
    def __init__(self, ram):
        self.ram = ram
        self.prims = []

    def u32(self, a):
        return struct.unpack_from('<I', self.ram, a - PSP)[0]

    def walk(self, start, limit=200000):
        st = dict(base=0, vaddr=0, iaddr=0, vtype=0, tex=0, texw=0, world=[1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1],
                  view=None, proj=None, vp=[240, -136, 0, 2048, 2048, 0], off=[1808, 1912], seg=0, wn=0, vn=0, pn=0,
                  world_m=[0.0] * 12, view_m=[0.0] * 12, proj_m=[0.0] * 16)
        st['view_m'] = [1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0]
        stack, pc = [], start
        for _ in range(limit):
            w = self.u32(pc)
            c, a = w >> 24, w & 0xFFFFFF
            nxt = pc + 4
            if c == 0x10:
                st['base'] = a
            elif c == 0x01:
                st['vaddr'] = ((st['base'] << 8) & 0x0F000000) | a
            elif c == 0x02:
                st['iaddr'] = ((st['base'] << 8) & 0x0F000000) | a
            elif c == 0x12:
                st['vtype'] = a
            elif c == 0x08:
                target = ((st['base'] << 8) & 0x0F000000) | a
                if target > pc + 0x2000 or target < pc:  # state block elsewhere: returns at its NOP pair
                    stack.append(nxt)
                nxt = target
            elif w == 0 and self.u32(pc + 4) == 0 and stack:
                nxt = stack.pop()
            elif c == 0x0A:
                stack.append(nxt)
                nxt = ((st['base'] << 8) & 0x0F000000) | a
            elif c == 0x0B:
                if not stack:
                    break
                nxt = stack.pop()
            elif c in (0x0C, 0x0F):
                if c == 0x0C:
                    break
            elif c == 0x42:
                st['seg'] += 1
                st['vp'][0] = f24(a)
            elif 0x43 <= c <= 0x47:
                st['vp'][c - 0x42] = f24(a)
            elif c == 0x4C:
                st['off'][0] = a / 16
            elif c == 0x4D:
                st['off'][1] = a / 16
            elif c == 0x3A:
                st['wn'] = a
            elif c == 0x3B:
                if st['wn'] < 12:
                    st['world_m'][st['wn']] = f24(a)
                st['wn'] += 1
            elif c == 0x3C:
                st['vn'] = a
            elif c == 0x3D:
                if st['vn'] < 12:
                    st['view_m'][st['vn']] = f24(a)
                st['vn'] += 1
            elif c == 0x3E:
                st['pn'] = a
            elif c == 0x3F:
                if st['pn'] < 16:
                    st['proj_m'][st['pn']] = f24(a)
                st['pn'] += 1
                if st['pn'] == 16:
                    st['proj'] = list(st['proj_m'])
                    st['projaddr'] = pc - 64
            elif c == 0xA0:
                st['tex'] = (st['tex'] & 0xFF000000) | a
            elif c == 0xA8:
                st['tex'] = (st['tex'] & 0x00FFFFFF) | ((a & 0x0F0000) << 8)
            elif c == 0x04:
                self.prim(pc, a, st)
            pc = nxt
        return self.prims

    def positions(self, vt, addr, count, iaddr):
        tc, col, nrm, pos, wt, idx = vt & 3, (vt >> 2) & 7, (vt >> 5) & 3, (vt >> 7) & 3, (vt >> 9) & 3, (vt >> 11) & 3
        wc = ((vt >> 14) & 7) + 1 if wt else 0
        size = {0: 0, 1: 1, 2: 2, 3: 4}
        csize = {0: 0, 4: 2, 5: 2, 6: 2, 7: 4}.get(col, 0)
        off, align = 0, 1
        off += size[wt] * wc
        align = max(align, size[wt])
        if tc:
            off = (off + size[tc] - 1) // size[tc] * size[tc]
            off += 2 * size[tc]
            align = max(align, size[tc])
        if csize:
            off = (off + csize - 1) // csize * csize
            off += csize
            align = max(align, csize)
        if nrm:
            off = (off + size[nrm] - 1) // size[nrm] * size[nrm]
            off += 3 * size[nrm]
            align = max(align, size[nrm])
        ps = size[pos]
        off = (off + ps - 1) // ps * ps
        poff = off
        off += 3 * ps
        align = max(align, ps)
        stride = (off + align - 1) // align * align
        fmt = {1: '<3b', 2: '<3h', 3: '<3f'}[pos]
        out = []
        for i in range(count):
            j = i
            if idx == 1:
                j = self.ram[iaddr + i - PSP]
            elif idx == 2:
                j = struct.unpack_from('<H', self.ram, iaddr + 2 * i - PSP)[0]
            out.append(struct.unpack_from(fmt, self.ram, addr + j * stride + poff - PSP))
        return out, pos, stride

    def prim(self, pc, a, st):
        kind, count = a >> 16 & 7, a & 0xFFFF
        vt = st['vtype']
        through = bool(vt & (1 << 23))
        try:
            pts, pos, stride = self.positions(vt, st['vaddr'], count, st['iaddr'])
        except (struct.error, IndexError):
            pts, pos, stride = [], 0, 0
        box = None
        xs, ys = [], []
        for p in pts:
            if through:
                x, y = p[0], p[1]
            else:
                scale = {1: 1 / 127, 2: 1 / 32767, 3: 1}[pos] if not through else 1
                v = [p[0] * scale, p[1] * scale, p[2] * scale, 1]
                wm, vm = st['world_m'], st['view_m']
                wv = [wm[0] * v[0] + wm[3] * v[1] + wm[6] * v[2] + wm[9],
                      wm[1] * v[0] + wm[4] * v[1] + wm[7] * v[2] + wm[10],
                      wm[2] * v[0] + wm[5] * v[1] + wm[8] * v[2] + wm[11]]
                vv = [vm[0] * wv[0] + vm[3] * wv[1] + vm[6] * wv[2] + vm[9],
                      vm[1] * wv[0] + vm[4] * wv[1] + vm[7] * wv[2] + vm[10],
                      vm[2] * wv[0] + vm[5] * wv[1] + vm[8] * wv[2] + vm[11], 1]
                if st['proj'] is None:
                    continue
                cl = mul4(st['proj'], vv)
                if cl[3] == 0:
                    continue
                vp, off = st['vp'], st['off']
                x = vp[3] + vp[0] * cl[0] / cl[3] - off[0]
                y = vp[4] + vp[1] * cl[1] / cl[3] - off[1]
            xs.append(x)
            ys.append(y)
        if xs:
            box = (min(xs), min(ys), max(xs), max(ys))
        proj = st['proj']
        pk = 'thru' if through else ('none' if proj is None else
                                     'ortho' if abs(proj[0] - 2 / 480) < 1e-5 else
                                     'bg' if abs(proj[0] - 0.5758) < 1e-3 else
                                     'board' if abs(proj[0] - 0.794) < 1e-3 else f'p{proj[0]:.4f}')
        self.prims.append(dict(pc=pc, seg=st['seg'], kind=kind, count=count, vtype=vt, proj=pk, tex=st['tex'],
                               box=box, projaddr=st.get('projaddr'), vp=list(st['vp'])))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('ram', type=Path)
    parser.add_argument('start', type=lambda t: int(t, 0))
    args = parser.parse_args()
    ram = args.ram.read_bytes()
    for p in Walker(ram).walk(args.start):
        b = p['box']
        box = f'{b[0]:7.1f} {b[1]:6.1f} {b[2]:7.1f} {b[3]:6.1f}' if b else '      -'
        print(f"{p['pc']:08x} seg{p['seg']:3d} {p['proj']:6s} k{p['kind']} n{p['count']:4d} vt{p['vtype']:06x} "
              f"tex{p['tex']:08x} {box}")


if __name__ == '__main__':
    main()
