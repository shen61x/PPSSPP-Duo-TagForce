#!/usr/bin/env python3
"""Locate the TF3 draw overlay in a local Libretro snapshot and read its HUD fields."""

import argparse
from mmap import ACCESS_READ, mmap
from pathlib import Path
from struct import unpack_from

PSP_BASE = 0x08000000
DRAW_NAME = b'modduel_draw\0'
ENGINE_NAME = b'modduel_eng\0'
TURN = 0x24BDE0
CARD = 0x959A0
HUD = (0xA6E40, 0xA6E44, 0xA6E60, 0xA6E6C)


def locate(ram, module, name=DRAW_NAME, minimum=HUD[-1] + 4):
    if len(module) < 84 or module[:6] != b'\x7fELF\x01\x01':
        raise ValueError('Unerwartetes PSP-ELF')
    program_headers = unpack_from('<I', module, 28)[0]
    kind, offset, vaddr, _, file_size, memory_size = unpack_from('<6I', module, program_headers)
    name_pos = module.find(name, offset, offset + file_size) - offset
    if kind != 1 or vaddr != 0 or name_pos < 0 or memory_size < minimum:
        raise ValueError('Unerwartetes Duellmodul')
    candidates = []
    pos = ram.find(name)
    while pos >= 0:
        base = pos - name_pos
        if base >= 0 and base + memory_size <= len(ram) and ram[base:base + 4] == module[offset:offset + 4]:
            candidates.append(base)
        pos = ram.find(name, pos + 1)
    if len(candidates) > 1:
        raise ValueError('Mehrdeutige Duellmodulbasis')
    return candidates[0] if candidates else None


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('draw_prx', type=Path)
    parser.add_argument('ram', type=Path)
    parser.add_argument('--expect', type=int, nargs=5, metavar=('CARD', 'OWN_LP', 'OPP_LP', 'SIDE', 'PHASE'))
    parser.add_argument('--engine', type=Path, help='liest die Spielzugnummer aus rel_duel_eng.prx')
    parser.add_argument('--expect-turn', type=int)
    args = parser.parse_args()
    module = args.draw_prx.read_bytes()
    with args.ram.open('rb') as file, mmap(file.fileno(), 0, access=ACCESS_READ) as ram:
        base = locate(ram, module)
        if base is None:
            if args.expect is not None or args.expect_turn is not None:
                raise SystemExit('Duellmodul ist nicht geladen')
            print('Kein Duellmodul geladen')
            return
        card = unpack_from('<i', ram, base + CARD)[0]
        values = [card, *(unpack_from('<I', ram, base + field)[0] for field in HUD)]
        turn = None
        if args.engine is not None:
            engine = locate(ram, args.engine.read_bytes(), ENGINE_NAME, TURN + 4)
            if engine is not None:
                turn = 1 + unpack_from('<I', ram, engine + TURN)[0]
        print(f'{args.ram.name} Modul=0x{PSP_BASE + base:08X} Karte={card} '
              f'LP={values[1]}:{values[2]} Seite={values[3]} Phase={values[4]}'
              + (f' Spielzug={turn}' if turn is not None else ''))
        if args.expect is not None and args.expect != values:
            raise SystemExit(f'Erwartet {args.expect}, gelesen {values}')
        if args.expect_turn is not None and args.expect_turn != turn:
            raise SystemExit(f'Spielzug erwartet {args.expect_turn}, gelesen {turn}')


if __name__ == '__main__':
    main()
