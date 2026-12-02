#!/usr/bin/env python3
"""Code patches for the 16:9 Duo field of Tag Force 3 (ULES01183 v1.02), research and table check.

The duel module draws the field around a fixed "field centre" (314, 132) right of the card panel.
Every place that uses that centre is listed here with its original and replacement instruction;
the replacement moves the centre to the screen centre (240) so the field is drawn in the middle of
the full 480x272 picture. Offsets are relative to modduel_draw's load address (vaddr 0).

`check` validates the table against rel_duel_draw.prx; `java` prints the table for TagForce3Profile.
"""
import argparse
import struct
import sys
from pathlib import Path

TEXT_FILE_OFFSET = 0x54  # file offset of vaddr 0 in rel_duel_draw.prx
FIELD_X, SCREEN_X = 314, 240
DX = SCREEN_X - FIELD_X


def addiu_zero(op, value):
    """addiu rt, zero, imm with a new immediate."""
    assert op >> 21 == 0x2400 >> 5 and (op >> 26) == 0x09, hex(op)
    return (op & 0xFFFF0000) | (value & 0xFFFF)


def lui(op, value):
    assert op >> 26 == 0x0F, hex(op)
    return (op & 0xFFFF0000) | value


# (offset, what, kind, original immediate): kind 'imm' = addiu rt, zero, imm; 'luif' = lui of a float.
SITES = [
    # 3D field viewport: sceGuViewport(2122, 2044, 960, 544) at the start of the field layers.
    (0x1510C, 'Feld-Viewport', 'imm', 2122),
    (0x15230, 'Feld-Viewport', 'imm', 2122),
    (0x38470, 'Feld-Viewport', 'imm', 2122),
    (0x39830, 'Feld-Viewport', 'imm', 2122),
    # 3D -> 2D projections of field positions (deck counters, values on cards, cursor ...).
    (0x101F0, 'Projektion', 'imm', 2122),
    (0x10554, 'Projektion', 'imm', 2122),
    (0x165C0, 'Projektion', 'imm', 2122),
    (0x17520, 'Projektion', 'imm', 2122),
    (0x18030, 'Projektion', 'imm', 2122),
    (0x68970, 'Projektion', 'imm', 2122),
    (0x6FAE4, 'Projektion', 'imm', 2122),
    # Same projection written as 2048.0 + 74.0 (field centre offset as float) -> + 0.0.
    (0x2C5C4, 'Projektion 74.0', 'luio', 0x4294),
    (0x2CD8C, 'Projektion 74.0', 'luio', 0x4294),
    (0x2D2C8, 'Projektion 74.0', 'luio', 0x4294),
    (0x2D848, 'Projektion 74.0', 'luio', 0x4294),
    (0x2DE48, 'Projektion 74.0', 'luio', 0x4294),
    (0x2E520, 'Projektion 74.0', 'luio', 0x4294),
    (0x2F104, 'Projektion 74.0', 'luio', 0x4294),
    (0x2F614, 'Projektion 74.0', 'luio', 0x4294),
    (0x2FB24, 'Projektion 74.0', 'luio', 0x4294),
    (0x30038, 'Projektion 74.0', 'luio', 0x4294),
    (0x3054C, 'Projektion 74.0', 'luio', 0x4294),
    (0x30A5C, 'Projektion 74.0', 'luio', 0x4294),
    (0x30F6C, 'Projektion 74.0', 'luio', 0x4294),
    (0x31480, 'Projektion 74.0', 'luio', 0x4294),
    (0x31994, 'Projektion 74.0', 'luio', 0x4294),
    (0x31EA4, 'Projektion 74.0', 'luio', 0x4294),
    (0x380FC, 'Projektion 74.0', 'luio', 0x4294),
    # Field centre as integer x (layers and boxes centred on the field).
    (0x221F0, 'Feldmitte', 'imm', 314),
    (0x22880, 'Feldmitte', 'imm', 314),
    (0x24974, 'Feldmitte', 'imm', 314),
    (0x338A4, 'Feldmitte', 'imm', 314),
    (0x34F54, 'Feldmitte', 'imm', 314),
    (0x37248, 'Feldmitte', 'imm', 314),
    (0x59D20, 'Feldmitte', 'imm', 314),
    (0x66850, 'Feldmitte', 'imm', 314),
    (0x6B9A0, 'Feldmitte', 'imm', 314),
    (0x6C830, 'Feldmitte', 'imm', 314),
    # Field centre as float 314.0 (effects drawn around the field centre).
    (0x33DC8, 'Feldmitte float', 'luif', 0x439D),
    (0x3408C, 'Feldmitte float', 'luif', 0x439D),
    (0x35114, 'Feldmitte float', 'luif', 0x439D),
    (0x36B68, 'Feldmitte float', 'luif', 0x439D),
    (0x670D0, 'Feldmitte float', 'luif', 0x439D),
]
FLOAT_240 = 0x4370

# Whole-instruction replacements: (offset, what, original, replacement).
OPS = [
    # Phase bar: x read from its object (stored 314 at creation) -> constant field centre.
    (0x2A48C, 'Feldmitte (Objekt D+2a3d0)', 0x8E450010, 0x240500F0),  # lw a1, 16(s2) (stored 314) -> 240
    # Top HUD (D+189e8). Section A (LP bar art, layout 0x20002, plus the banner D+182f0 with its
    # state machine) and section B (LP gauges) keep running and are moved out of the picture; only
    # section C (LP numbers, turn, names: drawing only) is skipped. Skipping section A changed the
    # duel end in the lab (no "DU VERLIERST", no loser scene), so no code with logic is skipped.
    # No jal is touched: jal targets are relocated when the module loads (the PRX holds other words).
    (0x18B40, 'LP-Zahlen und Spielzug aus', 0x00408021, 0x100000C4),  # s0 = layer -> b D+18e54
    (0x18B44, 'LP-Zahlen und Spielzug aus', 0x3C020004, 0x00408021),  # delay slot: s0 = layer
    # LP and turn bar art (layout 0x20002, D+199c4: loads it and draws it, nothing else). Loaded on
    # its first draw, so moving its origin by data comes one frame late; the function returns
    # instead (v0 = a0, the draw context it would return).
    (0x199C4, 'LP-Leistengrafik aus', 0x27BDFF90, 0x03E00008),  # addiu sp, sp, -112 -> jr ra
    (0x199C8, 'LP-Leistengrafik aus', 0xAFBF000C, 0x00801021),  # sw ra, 12(sp) -> addu v0, a0, zero
    # Banners on the field ("DU VERLIERST" ...): x offset 40(s0) is 0 for every caller -> -74.0.
    (0x183A4, 'Banner x', 0xC6010028, 0x3C08C294),  # lwc1 f1, 40(s0) -> lui t0, 0xc294
    (0x183C4, 'Banner x', 0xE7A10034, 0xAFA80034),  # swc1 f1, 52(sp) -> sw t0, 52(sp)
    # Card panel on the left (D+d6d8, called once per frame from the HUD dispatcher D+1ae20).
    (0x1AE64, 'Kartenpanel aus', 0x50400004, 0x10000004),  # beql v0, zero -> b (always skip the call)
]

# Duellists' pictures to the top corners (x, y of the frame; the small partner icon follows).
CORNERS = [
    (0x18F10, 'Profilbild links x', 147, 2),
    (0x18F14, 'Profilbild links y', 27, 2),
    (0x18F28, 'Profilbild rechts y', 27, 2),
    (0x1AA40, 'Partnersymbol x', 148, 3),
    (0x1AA48, 'Partnersymbol y', 75, 50),
    # Big card shown on the field (chain question, effect animations): D+7d7f4 at x = 314 - 54.
    (0x226F0, 'Karte groß x', 260, 260 + DX),
    (0x34148, 'Karte groß x', 260, 260 + DX),
    (0x3552C, 'Karte groß x', 260, 260 + DX),
    # LP gauges (section B, D+18ffc) above the picture.
    (0x18AC8, 'LP-Balken y', 1, -100),
    (0x18B0C, 'LP-Balken y', 1, -100),
    # Glow around the picture of the duellist whose turn it is (D+1a870): left x, y for both sides.
    (0x1A8B0, 'Zugrahmen links x', 138, -7),
    (0x1A8B8, 'Zugrahmen y', 18, -7),
    (0x1A8BC, 'Zugrahmen y', 18, -7),
]


# Full-screen layouts (EHF resources) with absolute node positions, drawn by BOOT.BIN's layout
# renderer at the origin stored in their instance. The module keeps each loaded resource's address
# in its resource table (D+91be0, 20 bytes per entry, address in word 4); the instance is at
# resource + 0x60 (resource word 6; word 14 = 0 means "no separate instance"). Guards check the
# EHF magic, the instance offset and the instance size 480x272 before the origin (x, y halfwords)
# is set. One set per resource, so one that is not loaded yet does not hold back the other.
EHF_MAGIC = 0x1A464845


def layout(pointer, origin):
    return [
        (pointer, 0x00, EHF_MAGIC, EHF_MAGIC, 'EHF-Kennung'),
        (pointer, 0x18, 0x60, 0x60, 'Instanz bei +0x60'),
        (pointer, 0x38, 0, 0, 'keine eigene Instanz'),
        (pointer, 0x70, 0x011001E0, 0x011001E0, 'Layout 480x272'),
        (pointer, 0x74, 0x00000000, origin, 'Ursprung'),
    ]


# Result banners ("DU GEWINNST", "DU VERLIERST", "UNENTSCHIEDEN": duel_win10/lose10/draw10.ehf of the
# language's basic_l_*.ehp). D+182f0 draws the active one (resource address in D+a6d98) with the x
# offset that 'Banner x' sets to -74 so the lettering is centred. The same layout holds a full-screen
# dimming quad (0..2047 x 0..1160 at scale 480/2048, 16-bit positions, vertex type 0x100), which then
# ended at x 406 and left the right 74 pixels bright. Its right edge goes to 2367 (+320 units, 75 px):
# with the offset it covers 0..480 again. The quad lies at section + 0x48, the section offset being
# header word 10 (+0x28) of the EHF; it differs per banner and language (ger win/lose 0x3e0, draw
# 0x460; eng 0x2e0 and 0x210). SECTION marks such offsets for the emulator (DuoPatch.h).
def section(word, rel):
    return (word + 1) << 24 | rel


QUAD_X = 2047 + 320
BANNER_QUAD = [  # (relative offset, original word, replacement word): x/y/z as u16 per vertex
    (0x48, 0x04880000, 0x04880000),
    (0x4C, 0x07FF4000, QUAD_X << 16 | 0x4000),
    (0x50, 0x40000488, 0x40000488),
    (0x54, 0x00000000, 0x00000000),
    (0x58, 0x07FF4000, QUAD_X << 16 | 0x4000),
    (0x5C, 0x40000000, 0x40000000),
]
LAYOUTS = {
    'PHASE': layout(0x91C18, DX & 0xFFFF),  # 0x20003 phase bar: x - 74
    'BANNER': [(0xA6D98, 0x00, EHF_MAGIC, EHF_MAGIC, 'EHF-Kennung')]
    + [(0xA6D98, section(10, rel), orig, repl, 'Abdunklung rechts' if orig != repl else 'Abdunklung (Prüfung)')
       for rel, orig, repl in BANNER_QUAD],
}
LAYOUT = LAYOUTS['PHASE']


def table(module):
    def word(off):
        return struct.unpack_from('<I', module, TEXT_FILE_OFFSET + off)[0]
    rows = []
    for off, what, kind, imm in SITES:
        op = word(off)
        if kind == 'imm':
            if op & 0xFFFF != imm:
                raise ValueError(f'{off:#x}: {op:08x} hat nicht {imm}')
            rows.append((off, what, op, addiu_zero(op, imm + DX)))
        else:
            if op >> 26 != 0x0F or op & 0xFFFF != imm:
                raise ValueError(f'{off:#x}: {op:08x} ist nicht lui {imm:#x}')
            rows.append((off, what, op, lui(op, FLOAT_240 if kind == 'luif' else 0)))
    for off, what, old, new in CORNERS:
        op = word(off)
        if op >> 26 != 0x09 or (op >> 21) & 31 != 0 or op & 0xFFFF != old:
            raise ValueError(f'{off:#x}: {op:08x} ist nicht addiu zero, {old}')
        rows.append((off, what, op, addiu_zero(op, new)))
    for off, what, orig, repl in OPS:
        if word(off) != orig:
            raise ValueError(f'{off:#x}: {word(off):08x} statt {orig:08x}')
        rows.append((off, what, orig, repl))
    offsets = [r[0] for r in rows]
    if len(set(offsets)) != len(offsets):
        raise ValueError('doppelte Stelle')
    return sorted(rows)


def check_banners(archive):
    """The three result banners of one basic_l_*.ehp hold the quad exactly where BANNER expects it."""
    if archive[:3] != b'EHP':
        raise ValueError('kein EHP-Archiv')
    count, = struct.unpack_from('<I', archive, 12)
    found = []
    for i in range(count):
        name_at, data_at = struct.unpack_from('<II', archive, 16 + 8 * i)
        end = archive.index(b'\0', name_at)
        name = archive[name_at:end].decode('ascii')
        if name not in ('duel_win10.ehf', 'duel_lose10.ehf', 'duel_draw10.ehf'):
            continue
        size, = struct.unpack_from('<I', archive, end + 1)
        ehf = archive[data_at:data_at + size]
        if struct.unpack_from('<I', ehf, 0)[0] != EHF_MAGIC:
            raise ValueError(f'{name}: keine EHF-Kennung')
        sec, = struct.unpack_from('<I', ehf, 0x28)
        for rel, orig, _ in BANNER_QUAD:
            if struct.unpack_from('<I', ehf, sec + rel)[0] != orig:
                raise ValueError(f'{name}: Abdunklung nicht bei Abschnitt {sec:#x} + {rel:#x}')
        found.append((name, sec))
    if len(found) != 3:
        raise ValueError('nicht alle drei Ergebnisbanner gefunden')
    return found


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('command', choices=['check', 'java'])
    parser.add_argument('--draw', type=Path, default=Path(__file__).resolve().parents[1] / '.local/disc/rel_duel_draw.prx')
    args = parser.parse_args()
    rows = table(args.draw.read_bytes())
    if args.command == 'check':
        for off, what, orig, repl in rows:
            print(f'{off:06x} {orig:08x} -> {repl:08x}  {what}')
        print(f'{len(rows)} Stellen geprüft')
        for name, rs in LAYOUTS.items():
            for ptr, off, orig, repl, what in rs:
                print(f'*(D+{ptr:x})+{off:#04x} {orig:08x} -> {repl:08x}  {name}: {what}')
        banners = sorted(args.draw.parent.glob('basic_l_*.ehp'))
        for path in banners:
            for name, found in check_banners(path.read_bytes()):
                print(f'{path.name} {name}: Abdunklung bei Abschnitt {found:#x} + 0x48')
        if banners:
            print(f'Ergebnisbanner in {len(banners)} Sprachdateien geprüft')
    else:
        print(java(rows), end='')


def java(rows):
    def block(name, values, width):
        out = f'\tstatic final int[] {name} = {{\n'
        for i in range(0, len(values), 8):
            out += '\t\t' + ', '.join(f'0x{v:0{width}X}' for v in values[i:i + 8]) + ',\n'
        return out + '\t};\n'
    return (JAVA_BEGIN + '\n' + block('WIDE_OFFSETS', [r[0] for r in rows], 5)
            + block('WIDE_ORIGINALS', [r[2] for r in rows], 8) + block('WIDE_REPLACEMENTS', [r[3] for r in rows], 8)
            + ''.join(block(f'{n}_POINTERS', [r[0] for r in rs], 5) + block(f'{n}_OFFSETS', [r[1] for r in rs], 8)
                      + block(f'{n}_ORIGINALS', [r[2] for r in rs], 8) + block(f'{n}_REPLACEMENTS', [r[3] for r in rs], 8)
                      for n, rs in LAYOUTS.items())
            + JAVA_END + '\n')


JAVA_BEGIN = '\t// BEGIN tools/tf3_wide.py java'
JAVA_END = '\t// END tools/tf3_wide.py java'


if __name__ == '__main__':
    sys.exit(main())
