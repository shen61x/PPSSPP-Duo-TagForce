#!/usr/bin/env python3
"""Duel speed for Tag Force 3 (ULES01183 v1.02): code table for the game's frame pacing.

The game paces itself in one function of its main module (BOOT.BIN, `modehsys`, loaded at
0x08804000): BOOT+0x1ED10 runs once per game frame from the main loop. It syncs the GE, waits for
vblank (in 30 fps mode until two vblanks have passed since the last frame), swaps the framebuffer
and counts the frame at BOOT+0x11E9B4. Game logic, animations, AI pauses and the game's own timers
all count these frames; nothing in a duel measures real time.

The patch replaces 11 words before the first vblank wait (BOOT+0x1ED3C..0x1ED64): in a frame whose
counter is not a multiple of N, and while no button is held, it branches past both waits to
BOOT+0x1ED94. N game frames then share one display period, so the duel runs N times as fast; the
swap, the GE sync, the counter and the input read stay in every frame. Held buttons (BOOT+0x120918,
the game's own pad state with the analog directions) bring back the original pacing at once, so
cursor repeat, menus and holding a button for a manual chain run at the original speed.

Switching while the game runs: from BOOT+0x1ED68 on, including both waits and their return
addresses, the function is unchanged, so the game thread, which waits for vblank inside this
function at almost every frame boundary, resumes the same code in either version. The emulator
writes the words only while no thread's PC lies inside the replaced words (DuoBridge.cpp). The 60
fps branch of the original (mode word BOOT+0x11E9B8) is left out: it is 30 in all 140 lab RAM dumps
and no module calls its setter.

The music runs on its own audio thread that real time paces, so it keeps its speed and pitch.

`table(boot, n)` returns (offset, original, replacement) for every word that differs. The
originals are the words of BOOT.BIN relocated to 0x08804000 (the module's relocation table, not a
guess), so jal and lui/lo words are compared exactly as they are in RAM.
"""
import argparse
import struct
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
BASE = 0x08804000
FUNC, FUNC_END = 0x1ED10, 0x1EDFC  # 59 words, the next function starts at FUNC_END
FIRST, LAST = 0x1ED40, 0x1ED64  # the replaced words; from 0x1ED68 on the function is unchanged
# 0x1ED3C (delay slot of jal GE_FLUSH) and 0x1ED58 stay original: a delay slot belongs to the JIT block of
# its branch, so a patch there needs the branch's block invalidated too (missed on the Thor in 0.2.5).
SITES = (0x1ED40, 0x1ED44, 0x1ED48, 0x1ED4C, 0x1ED50, 0x1ED54, 0x1ED5C, 0x1ED60, 0x1ED64)
SKIP_TO = 0x1ED94  # after the second vblank wait
WAIT1, WAIT2 = 0x1ED74, 0x1ED8C  # the original's two vblank waits (unchanged)
STATE = 0x11E9A8  # +0 hcount, +8 callback, +12 frame counter, +16 mode (30/60), +20 last vcount
PAD_HELD = 0x120918  # buttons held incl. analog directions, written by BOOT+0x24244 each frame
SPEEDS = (2, 4)  # 3x was dropped in 0.2.6 (uneven at 60 fps, and N must be a power of two for andi)
FPS60 = (2, 4)  # every game frame shown at 60 fps (n/2 frames per vblank)
# Callees (BOOT offsets): HLE stubs and BOOT functions the original calls.
GET_ACC_HCOUNT, GET_VCOUNT, WAIT_VBLANK_CB = 0x6E76C, 0x6E784, 0x6E77C
GE_SYNC, GE_FLUSH, SWAP, NEXT_LIST = 0x15E4, 0x3FEC, 0xEA8, 0x1FC34

REG = {name: i for i, name in enumerate(
    'zero at v0 v1 a0 a1 a2 a3 t0 t1 t2 t3 t4 t5 t6 t7 s0 s1 s2 s3 s4 s5 s6 s7 t8 t9 k0 k1 gp sp fp ra'.split())}


def _i(op, rs, rt, imm):
    return (op << 26) | (REG[rs] << 21) | (REG[rt] << 16) | (imm & 0xFFFF)


def _r(rs, rt, rd, fn, sa=0):
    return (REG[rs] << 21) | (REG[rt] << 16) | (REG[rd] << 11) | (sa << 6) | fn


def relocated(boot):
    """{offset: word} of FUNC..FUNC_END after loading BOOT.BIN at BASE (R_MIPS_26/HI16/LO16)."""
    shoff, = struct.unpack_from('<I', boot, 0x20)
    shnum, shstrndx = struct.unpack_from('<HH', boot, 0x30)
    sections = [struct.unpack_from('<10I', boot, shoff + 40 * i) for i in range(shnum)]
    strtab = sections[shstrndx][4]

    def name(s):
        return boot[strtab + s[0]:boot.index(b'\0', strtab + s[0])]
    text = next(s for s in sections if name(s) == b'.text')
    if text[3] != 0 or text[5] < FUNC_END:
        raise ValueError('Unerwartetes BOOT.BIN')
    text_off = text[4]
    words = {a: struct.unpack_from('<I', boot, text_off + a)[0] for a in range(FUNC, FUNC_END, 4)}
    relocs = []
    for s in sections:
        if s[1] == 0x700000A0 and name(s) == b'.rel.text':
            relocs += [struct.unpack_from('<II', boot, s[4] + 8 * i) for i in range(s[5] // 8)]
    for k, (offset, info) in enumerate(relocs):
        kind = info & 0xFF
        if offset not in words:
            continue
        w = words[offset]
        if kind == 4:  # R_MIPS_26
            words[offset] = (w & 0xFC000000) | ((((w & 0x03FFFFFF) << 2) + BASE) >> 2 & 0x03FFFFFF)
        elif kind == 5:  # R_MIPS_HI16, paired with the next LO16
            lo_offset = next(o for o, i in relocs[k + 1:] if i & 0xFF == 6)
            lo = struct.unpack_from('<h', boot, text_off + lo_offset)[0]
            full = ((w & 0xFFFF) << 16) + lo + BASE
            words[offset] = (w & 0xFFFF0000) | (((full + 0x8000) >> 16) & 0xFFFF)
        elif kind == 6:  # R_MIPS_LO16
            words[offset] = (w & 0xFFFF0000) | ((w + BASE) & 0xFFFF)
        elif kind == 0:
            continue
        else:
            raise ValueError(f'Unerwartete Relokation {kind} bei {offset:#x}')
    return words


def _common(k):
    """1ED40..1ED54: frame counter % k (k a power of two) unless a button is held; skip both waits if != 0."""
    held = PAD_HELD - STATE
    assert -0x8000 <= held < 0x8000 and k & (k - 1) == 0
    return [
        _i(0x23, 's0', 's1', 12),              # 1ED40 lw s1, 12(s0): frame counter
        _i(0x23, 's0', 'v0', held),            # 1ED44 lw v0, held(s0): buttons held (game's pad state)
        _i(0x0C, 's1', 's1', k - 1),           # 1ED48 andi s1, s1, k-1
        _r('zero', 'v0', 's1', 0x0B),          # 1ED4C movn s1, zero, v0: a held button -> no skip
        _i(0x05, 's1', 'zero', (SKIP_TO - 0x1ED54) // 4),  # 1ED50 bne s1, zero, SKIP_TO (no wait)
        _i(0x23, 's0', 's1', 20),              # 1ED54 lw s1, 20(s0): last vcount (delay slot)
    ]


def assemble(n):
    """Speed n (2 or 4) at 30 fps: n frames per two vblanks; held button -> original pacing."""
    if n not in SPEEDS:
        raise ValueError('Geschwindigkeit 2 oder 4')
    code = _common(n) + [
        0x0C000000 | ((BASE + GET_VCOUNT) >> 2 & 0x03FFFFFF),  # 1ED5C jal sceDisplayGetVcount
        0,                                     # 1ED60 nop
        _r('v0', 's1', 'v0', 0x23),            # 1ED64 subu v0, v0, s1 -> original 30 fps wait from 1ED68
    ]
    return list(zip(SITES, code))


def assemble60(n):
    """Speed n at 60 fps: n/2 frames per vblank, each with one wait (the game's own 60 fps branch),
    so every computed frame is shown. While a button is held: two waits per frame (original pace)."""
    if n not in FPS60:
        raise ValueError('60 fps nur bei 2× und 4×')
    code = _common(n // 2) + [
        _i(0x05, 'v0', 'zero', (WAIT1 - 0x1ED60) // 4),    # 1ED5C bne v0, zero, WAIT1: held -> two waits
        0,                                     # 1ED60 nop
        _i(0x04, 'zero', 'zero', (WAIT2 - 0x1ED68) // 4),  # 1ED64 b WAIT2: one wait (delay slot: original slti)
    ]
    return list(zip(SITES, code))


def table(boot, n):
    """[(BOOT offset, original, replacement)] of every word speed n changes."""
    original = relocated(boot)
    return [(o, original[o], w) for o, w in assemble(n) if w != original[o]]


def sites(boot):
    """Offsets and originals shared by all speeds, and the replacement per speed (same order)."""
    original = relocated(boot)
    offsets = [o for o, _ in assemble(SPEEDS[0])]
    replacements = {n: [w for _, w in assemble(n)] for n in SPEEDS}
    replacements.update({f'{n}f': [w for _, w in assemble60(n)] for n in FPS60})
    assert [o for o, _ in assemble60(FPS60[0])] == offsets
    originals = [original[o] for o in offsets]
    # Every site changes in every variant (the emulator only accepts code sites that change).
    assert all(w != o for ws in replacements.values() for w, o in zip(ws, originals))
    return offsets, originals, replacements


def java(boot):
    offsets, originals, replacements = sites(boot)

    def block(name, values, width, indent='\t'):
        out = f'{indent}static final int[] {name} = {{\n' if name else f'{indent}{{\n'
        for i in range(0, len(values), 8):
            out += indent + '\t' + ', '.join(f'0x{v:0{width}X}' for v in values[i:i + 8]) + ',\n'
        return out + indent + ('};\n' if name else '},\n')
    return (JAVA_BEGIN + '\n' + block('SPEED_OFFSETS', offsets, 5) + block('SPEED_ORIGINALS', originals, 8)
            + '\tstatic final int[][] SPEED_REPLACEMENTS = {\n'
            + ''.join(block(None, replacements[n], 8, '\t\t') for n in SPEEDS)
            + '\t};\n'
            + '\t/** 60 fps at speed 2 and 4 (every game frame shown, n/2 frames per vblank). */\n'
            + '\tstatic final int[][] FPS60_REPLACEMENTS = {\n'
            + ''.join(block(None, replacements[f'{n}f'], 8, '\t\t') for n in FPS60)
            + '\t};\n' + JAVA_END + '\n')


JAVA_BEGIN = '\t// BEGIN tools/tf3_speed.py java'
JAVA_END = '\t// END tools/tf3_speed.py java'


def check(boot, dumps):
    original = relocated(boot)
    offsets, _, variants = sites(boot)
    print(f'{len(variants)} Varianten ({", ".join(map(str, variants))}), {len(offsets)} Stellen')
    for n in SPEEDS:
        rows = table(boot, n)
        print(f'Geschwindigkeit {n}: {len(rows)} Wörter geändert (BOOT+0x{FIRST:X}..0x{LAST:X} ohne 0x1ED58), Rest der Funktion original')
    for path in dumps:
        ram = path.read_bytes()
        bad = [o for o in range(FUNC, FUNC_END, 4)
               if struct.unpack_from('<I', ram, BASE + o - 0x08000000)[0] != original[o]]
        if bad:
            raise SystemExit(f'{path.name}: {len(bad)} Abweichungen, zuerst {bad[0]:#x}')
        print(f'{path.name}: Original stimmt ({(FUNC_END - FUNC) // 4} Wörter)')
    print('Speed-Tabelle geprüft')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('command', choices=('check', 'java', 'dis'))
    parser.add_argument('--boot', type=Path, default=ROOT / '.local/disc/BOOT.BIN')
    parser.add_argument('--speed', type=int, default=4)
    parser.add_argument('--fps60', action='store_true', help='dis: 60-fps-Variante')
    parser.add_argument('dumps', type=Path, nargs='*', help='RAM-Abbilder (nur lokal) zum Abgleich')
    args = parser.parse_args()
    boot = args.boot.read_bytes()
    if args.command == 'check':
        check(boot, args.dumps)
    elif args.command == 'java':
        print(java(boot), end='')
    else:
        sys.path.insert(0, str(Path(__file__).resolve().parent))
        import mips_dis
        original = relocated(boot)
        patched = dict(assemble60(args.speed) if args.fps60 else assemble(args.speed))
        for o in range(FUNC, FUNC_END, 4):
            word = patched.get(o, original[o])
            mark = '*' if word != original[o] else ' '
            print(f'{o:05x}{mark} {mips_dis.dis(original[o], BASE + o):34} -> {mips_dis.dis(word, BASE + o)}')


if __name__ == '__main__':
    main()
