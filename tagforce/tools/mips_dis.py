#!/usr/bin/env python3
"""Minimal Allegrex/MIPS32 disassembler for local research on staged TF3 binaries."""
import struct
import sys

R = ['zero', 'at', 'v0', 'v1', 'a0', 'a1', 'a2', 'a3', 't0', 't1', 't2', 't3', 't4', 't5', 't6', 't7',
     's0', 's1', 's2', 's3', 's4', 's5', 's6', 's7', 't8', 't9', 'k0', 'k1', 'gp', 'sp', 'fp', 'ra']
I = {0x08: 'addi', 0x09: 'addiu', 0x0a: 'slti', 0x0b: 'sltiu', 0x0c: 'andi', 0x0d: 'ori', 0x0e: 'xori'}
M = {0x20: 'lb', 0x21: 'lh', 0x23: 'lw', 0x24: 'lbu', 0x25: 'lhu', 0x28: 'sb', 0x29: 'sh', 0x2b: 'sw',
}
B = {0x04: 'beq', 0x05: 'bne', 0x14: 'beql', 0x15: 'bnel'}
Z = {0x06: 'blez', 0x07: 'bgtz', 0x16: 'blezl', 0x17: 'bgtzl'}
F = {0x20: 'add', 0x21: 'addu', 0x22: 'sub', 0x23: 'subu', 0x24: 'and', 0x25: 'or', 0x26: 'xor',
     0x27: 'nor', 0x2a: 'slt', 0x2b: 'sltu', 0x0a: 'movz', 0x0b: 'movn', 0x2c: 'max', 0x2d: 'min'}


def simm(w):
    v = w & 0xffff
    return v - 0x10000 if v & 0x8000 else v


def dis(w, pc):
    op = w >> 26
    rs, rt, rd, sa, fn = (w >> 21) & 31, (w >> 16) & 31, (w >> 11) & 31, (w >> 6) & 31, w & 63
    if w == 0:
        return 'nop'
    if op == 0:
        if fn in F:
            return f'{F[fn]} {R[rd]}, {R[rs]}, {R[rt]}'
        if fn in (0, 2, 3):
            return f'{["sll", "", "srl", "sra"][fn]} {R[rd]}, {R[rt]}, {sa}'
        if fn in (4, 6, 7):
            return f'{["sllv", "", "srlv", "srav"][fn - 4]} {R[rd]}, {R[rt]}, {R[rs]}'
        if fn == 8:
            return f'jr {R[rs]}'
        if fn == 9:
            return f'jalr {R[rd]}, {R[rs]}'
        if fn in (0x18, 0x19, 0x1a, 0x1b):
            return f'{["mult", "multu", "div", "divu"][fn - 0x18]} {R[rs]}, {R[rt]}'
        if fn in (0x10, 0x12):
            return f'{"mfhi" if fn == 0x10 else "mflo"} {R[rd]}'
        return f'special {fn:#x}'
    if op == 0x0f:
        return f'lui {R[rt]}, {w & 0xffff:#x}'
    if op in I:
        imm = (w & 0xffff) if op in (0x0c, 0x0d, 0x0e) else simm(w)
        return f'{I[op]} {R[rt]}, {R[rs]}, {imm:#x}' if op in (0x0c, 0x0d, 0x0e) else f'{I[op]} {R[rt]}, {R[rs]}, {imm}'
    if op in M:
        return f'{M[op]} {R[rt]}, {simm(w)}({R[rs]})'
    if op in B:
        return f'{B[op]} {R[rs]}, {R[rt]}, {pc + 4 + 4 * simm(w):#x}'
    if op in Z:
        return f'{Z[op]} {R[rs]}, {pc + 4 + 4 * simm(w):#x}'
    if op == 1:
        name = {0: 'bltz', 1: 'bgez', 2: 'bltzl', 3: 'bgezl'}.get(rt, f'regimm{rt}')
        return f'{name} {R[rs]}, {pc + 4 + 4 * simm(w):#x}'
    if op == 0x11:  # COP1
        fmt, ft, fs, fd = rs, rt, rd, sa
        if fmt == 0:
            return f'mfc1 {R[rt]}, $f{fs}'
        if fmt == 4:
            return f'mtc1 {R[rt]}, $f{fs}'
        if fmt == 8:
            return f'bc1{"ft"[rt & 1]} {pc + 4 + 4 * simm(w):#x}'
        if fmt == 0x10:
            names = {0: 'add.s', 1: 'sub.s', 2: 'mul.s', 3: 'div.s', 4: 'sqrt.s', 5: 'abs.s', 6: 'mov.s', 7: 'neg.s',
                     0x24: 'cvt.w.s', 0x0d: 'trunc.w.s'}
            if fn in names:
                return f'{names[fn]} $f{fd}, $f{fs}' + (f', $f{ft}' if fn < 4 else '')
            if fn >= 0x30:
                return f'c.{fn & 15}.s $f{fs}, $f{ft}'
        if fmt == 0x14 and fn == 0x20:
            return f'cvt.s.w $f{fd}, $f{fs}'
        return f'cop1 {w:#010x}'
    if op in (0x31, 0x39):
        return f'{"lwc1" if op == 0x31 else "swc1"} $f{rt}, {simm(w)}({R[rs]})'
    if op in (2, 3):
        return f'{"j" if op == 2 else "jal"} {((pc + 4) & 0xf0000000) | ((w & 0x3ffffff) << 2):#x}'
    return f'.word {w:#010x}'


def main():
    path, start, count = sys.argv[1], int(sys.argv[2], 0), int(sys.argv[3], 0)
    delta = int(sys.argv[4], 0) if len(sys.argv) > 4 else 0  # file offset -> vaddr
    data = open(path, 'rb').read()
    for off in range(start, start + 4 * count, 4):
        w, = struct.unpack_from('<I', data, off)
        print(f'{off + delta:08x}: {w:08x}  {dis(w, off + delta)}')


if __name__ == '__main__':
    main()
