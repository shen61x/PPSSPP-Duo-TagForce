#!/usr/bin/env python3
"""Lab run of the 16:9 Duo field (separate test states only, lab RAM only).

Replays what the emulator's patch reconciler (android/jni/DuoBridge.cpp, UpdateCodePatchSet) does
after every frame: when modduel_draw is loaded and every site holds its original or replacement
word, the wanted words are written; layout sites go through the module's resource pointer and are
guarded. The libretro lab core runs a JIT that does not see code written from outside, so after a
code change the state is saved and loaded again (that clears the JIT cache, like the emulator's
InvalidateICacheRangeDeferred). Writes a CSV (frame, module, flags, code state, layout state) and
PNGs of the requested frames.
"""
import argparse
import csv
import ctypes as c
import re
import struct
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import runtime_probe as rp  # noqa: E402
import tf3_ram  # noqa: E402
import tf3_wide  # noqa: E402

PSP = 0x08000000
FIELD_FLAGS = 0xA99D0


class Lab(rp.Core):
    def ram(self):
        return self.lib.retro_get_memory_data(2), self.lib.retro_get_memory_size(2)

    def blob(self):
        a, n = self.ram()
        return c.string_at(a, n)

    def r32(self, psp):
        a, _ = self.ram()
        return struct.unpack('<I', c.string_at(a + psp - PSP, 4))[0]

    def w32(self, psp, value):
        a, _ = self.ram()
        c.memmove(a + psp - PSP, struct.pack('<I', value & 0xFFFFFFFF), 4)


def plan(current, sites, enabled):
    """Same decision as DuoPatch.h: 'mismatch', 'in_place' or 'write'."""
    wrong = 0
    for cur, (orig, repl) in zip(current, sites):
        want, other = (repl, orig) if enabled else (orig, repl)
        if cur == want:
            continue
        if cur != other:
            return 'mismatch'
        wrong += 1
    return 'write' if wrong else 'in_place'


def reconcile(lab, base, sets, enabled):
    """One frame of all patch sets (code first). Returns ([state per set], code written)."""
    states, wrote_code = [], False
    for kind, rows in sets:
        addresses = []
        for row in rows:
            if kind == 'code':
                addresses.append(PSP + base + row[0])
                continue
            pointer = lab.r32(PSP + base + row[0])
            if pointer < 0x08800000 or pointer >= 0x0A000000:
                addresses = None
                break
            offset, index = row[1] & 0xFFFFFF, row[1] >> 24 & 0x3F  # section offsets as in DuoPatch.h
            if index:
                section = lab.r32(pointer + 4 * (index - 1))
                if section >= 0x100000 or section & 3:
                    addresses = None
                    break
                offset += section
            target = pointer + offset
            if target + 4 > 0x0A000000:
                addresses = None
                break
            addresses.append(target)
        if addresses is None:
            states.append(0)
            continue
        sites = [(r[2], r[3]) for r in rows]
        want_on = enabled and (kind == 'code' or states[0] != 3)
        current = [lab.r32(a) for a in addresses]
        decision = plan(current, sites, want_on)
        if decision == 'mismatch':
            states.append(3)
            continue
        if decision == 'write':
            for a, cur, (orig, repl) in zip(addresses, current, sites):
                w = repl if want_on else orig
                if cur != w:
                    lab.w32(a, w)
            wrote_code |= kind == 'code'
        states.append(2 if want_on else 1)
    return states, wrote_code


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('library', type=Path)
    parser.add_argument('iso', type=Path)
    parser.add_argument('session')
    parser.add_argument('state')
    parser.add_argument('frames', type=int)
    parser.add_argument('--name', default='', help='Zusatz für Ausgabedateien')
    parser.add_argument('--off', action='store_true', help='Option aus (Originalanzeige)')
    parser.add_argument('--toggle', type=int, action='append', default=[], help='Option bei FRAME umschalten')
    parser.add_argument('--shot', type=int, action='append', default=[])
    parser.add_argument('--dump', type=int, action='append', default=[], help='RAM nach FRAME sichern (nur lokal)')
    parser.add_argument('--press', action='append', default=[], help='FRAME:TASTE:DAUER')
    parser.add_argument('--flush-at', type=int, action='append', default=[], help='Zustand bei FRAME speichern und neu laden (Labortest)')
    parser.add_argument('--poke', action='append', default=[],
                        help='FRAME:ADR:HEX in den Labor-RAM schreiben, z. B. Gegner-LP auf 0 für den Gewinnbildschirm')
    parser.add_argument('--skip-layout', action='append', default=[], help='Datensatz weglassen (z. B. BANNER für den Vorher-Vergleich)')
    parser.add_argument('--exclude', type=lambda t: int(t, 16), action='append', default=[], help='Stelle (hex) weglassen')
    args = parser.parse_args()
    if not re.fullmatch('[a-zA-Z0-9_-]*', args.session + args.state + args.name):
        parser.error('Ungültiger Name')
    root = rp.ROOT
    output = root / '.local/probe' / args.session
    draw = (root / '.local/disc/rel_duel_draw.prx').read_bytes()
    code = [r for r in tf3_wide.table(draw) if r[0] not in args.exclude]
    sets = [('code', code)] + [(n, [(p, o, a, b) for p, o, a, b, _ in rs]) for n, rs in tf3_wide.LAYOUTS.items()
                               if n not in args.skip_layout]
    presses = {}
    for spec in args.press:
        frame, key, hold = spec.split(':')
        presses[int(frame)] = (rp.BUTTONS[key], int(hold))
    pokes = {}
    for spec in args.poke:
        frame, address, data = spec.split(':')
        pokes.setdefault(int(frame), []).append((int(address, 16), bytes.fromhex(data)))
    lab = Lab(args.library.resolve(strict=True), args.iso.resolve(strict=True), output,
              (root / 'emulator/assets').resolve(strict=True))
    tag = f'wide-{args.state}{args.name}'
    enabled = not args.off
    try:
        lab.state(args.state, True)
        time.sleep(0.5)  # the core applies a loaded state asynchronously; waiting makes frame 0 exact
        rows, held, hold_left = [], 0, 0
        for frame in range(args.frames):
            if frame in args.toggle:
                enabled = not enabled
            base = tf3_ram.locate(lab.blob(), draw)
            states = [0] * len(sets)
            if base is not None:
                states, wrote = reconcile(lab, base, sets, enabled)
                if wrote or frame in args.flush_at:
                    lab.state(f'wideflush{tag}'.replace('-', '_'), False)
                    lab.state(f'wideflush{tag}'.replace('-', '_'), True)
                    time.sleep(0.5)
            for address, data in pokes.get(frame, []):
                a, _ = lab.ram()
                c.memmove(a + address - PSP, data, len(data))
            if frame in presses:
                held, hold_left = 1 << presses[frame][0], presses[frame][1]
            lab.run(1, held if hold_left > 0 else 0)
            hold_left -= 1
            flags = lab.r32(PSP + base + FIELD_FLAGS) if base is not None else None
            rows.append([frame, '' if base is None else hex(PSP + base), '' if flags is None else hex(flags),
                         ''.join(map(str, states)), int(enabled)])
            if frame in args.shot:
                lab.save_png(output / f'{tag}-{frame}.png')
            if frame in args.dump:
                (output / f'{tag}-{frame}.ram').write_bytes(lab.blob())
        with (output / f'{tag}.csv').open('w', newline='') as f:
            w = csv.writer(f)
            w.writerow(['frame', 'module', 'flags', 'states', 'enabled'])
            w.writerows(rows)
        print(output / f'{tag}.csv')
    finally:
        lab.close()


if __name__ == '__main__':
    main()
