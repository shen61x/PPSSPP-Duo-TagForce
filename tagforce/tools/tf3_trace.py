#!/usr/bin/env python3
"""Frame-by-frame trace of the TF3 duel screen in the libretro lab (separate test states only).

Per frame it records the draw module's layer flags, phase, LP, the panel card, and two measurements
of the picture itself: whether the card info panel is visible on the left (x < 140) and whether the
LP bar is visible at the top. Writes a CSV next to the session. Used to check that the Duo field
crop switches on exactly the first frame that shows the field.
"""
import argparse
import csv
import ctypes as c
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import runtime_probe as rp  # noqa: E402
import tf3_ram  # noqa: E402

PSP = 0x08000000


class Trace(rp.Core):
    def ram(self):
        address = self.lib.retro_get_memory_data(2)
        size = self.lib.retro_get_memory_size(2)
        return c.string_at(address, size)


def u32(ram, offset):
    return int.from_bytes(ram[offset:offset + 4], 'little', signed=True)


def picture(screen):
    """(field, blue): whether the duel field with its LP bar is on screen, and the raw detector count."""
    if screen is None:
        return None, 0
    width, height, pitch, pixels = screen

    def px(x, y):
        o = y * pitch + 4 * x
        return pixels[o + 2], pixels[o + 1], pixels[o]
    # The blue own-LP bar at the top left (PSP x 152..290, y 4..12; frame row = y - 1) is drawn only
    # with the duel field: not in cutscenes, black frames, card details or help.
    blue = sum(1 for x in range(152, 290, 4) for y in (4, 8, 12)
               if (lambda p: p[2] > 40 and p[2] > 2 * p[0] + 20)(px(x, y - 1)))
    return blue >= 40, blue


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('library', type=Path)
    parser.add_argument('iso', type=Path)
    parser.add_argument('session')
    parser.add_argument('state')
    parser.add_argument('frames', type=int)
    parser.add_argument('--press', action='append', default=[], help='FRAME:TASTE:DAUER')
    parser.add_argument('--draw', type=Path, default=rp.ROOT / '.local/disc/rel_duel_draw.prx')
    parser.add_argument('--shot', type=int, action='append', default=[], help='Bild nach FRAME speichern')
    parser.add_argument('--module-dump', type=Path, help='Ordner: Duellmodul-Speicher nach jedem --shot-Frame sichern')
    args = parser.parse_args()
    if not re.fullmatch('[a-zA-Z0-9_-]+', args.session + args.state):
        parser.error('Ungültiger Name')
    output = rp.ROOT / '.local/probe' / args.session
    core = Trace(args.library.resolve(strict=True), args.iso.resolve(strict=True), output,
                 (rp.ROOT / 'emulator/assets').resolve(strict=True))
    module = args.draw.read_bytes()
    presses = {}
    for spec in args.press:
        frame, key, hold = spec.split(':')
        presses[int(frame)] = (rp.BUTTONS[key], int(hold))
    held, hold_left = 0, 0
    try:
        core.state(args.state, True)
        rows = []
        for frame in range(args.frames):
            if frame in presses:
                held, hold_left = 1 << presses[frame][0], presses[frame][1]
            core.run(1, held if hold_left > 0 else 0)
            hold_left -= 1
            if frame in args.shot:
                core.save_png(output / f'trace-{args.state}-{frame}.png')
            ram = core.ram()
            base = tf3_ram.locate(ram, module)
            if args.module_dump and frame in args.shot and base is not None:
                args.module_dump.mkdir(parents=True, exist_ok=True)
                (args.module_dump / f'{args.state}-{frame}.bin').write_bytes(ram[base:base + 0x3A1810])
            panel, bar = picture(core.screen)
            if base is None:
                rows.append([frame, '', '', '', '', '', '', panel, bar])
                continue
            rows.append([frame, hex(u32(ram, base + 0xA99D0) & 0xFFFFFFFF), u32(ram, base + 0xA6E6C),
                         u32(ram, base + 0xA6E40), u32(ram, base + 0xA6E44), u32(ram, base + 0x959A0),
                         hex(PSP + base), panel, bar])
        out = output / f'trace-{args.state}.csv'
        with out.open('w', newline='') as f:
            writer = csv.writer(f)
            writer.writerow(['frame', 'flags', 'phase', 'lp_own', 'lp_opp', 'card', 'draw_base', 'field_visible', 'lp_bar_pixels'])
            writer.writerows(rows)
        print(out)
    finally:
        core.close()


if __name__ == '__main__':
    main()
