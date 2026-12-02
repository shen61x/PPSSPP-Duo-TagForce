#!/usr/bin/env python3
"""Interactive lab around runtime_probe.Core for RAM research on separate test states.

Only for local research on copies of test states. Writes go to emulated RAM, never to
the ISO. The memory stick is the session's own `save` folder below .local/probe.
"""

import argparse
import ctypes as c
from pathlib import Path
import re
import sys
import time

sys.path.insert(0, str(Path(__file__).resolve().parent))
import runtime_probe as rp  # noqa: E402

RAM_BASE = 0x08000000


class Lab(rp.Core):
    def ram(self):
        address = self.lib.retro_get_memory_data(2)
        size = self.lib.retro_get_memory_size(2)
        if not address or size != 32 * 1024 * 1024:
            raise RuntimeError('PSP-RAM nicht verfügbar')
        return address, size

    def offset(self, psp, length):
        _, size = self.ram()
        off = psp - RAM_BASE
        if off < 0 or length < 0 or off + length > size:
            raise ValueError('Adresse außerhalb des Benutzer-RAM')
        return off

    def peek(self, psp, length):
        address, _ = self.ram()
        return c.string_at(address + self.offset(psp, length), length)

    def poke(self, psp, data):
        address, _ = self.ram()
        c.memmove(address + self.offset(psp, len(data)), data, len(data))

    def find(self, needle, limit=64):
        address, size = self.ram()
        blob = c.string_at(address, size)
        hits, start = [], 0
        while len(hits) < limit:
            i = blob.find(needle, start)
            if i < 0:
                break
            hits.append(RAM_BASE + i)
            start = i + 1
        return hits


def number(text):
    return int(text, 0)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('library', type=Path)
    parser.add_argument('iso', type=Path)
    parser.add_argument('session')
    parser.add_argument('--assets', type=Path, default=rp.ROOT / 'emulator/assets')
    args = parser.parse_args()
    if not re.fullmatch('[a-zA-Z0-9_-]+', args.session):
        parser.error('Ungültiger Sitzungsname')
    output = rp.ROOT / '.local/probe' / args.session
    output.mkdir(parents=True, exist_ok=True)
    lab = Lab(args.library.resolve(strict=True), args.iso.resolve(strict=True), output,
              args.assets.resolve(strict=True))
    print('Zusätzlich: press TASTE [HALTEN [DANACH]] | peek ADR LEN | poke ADR HEX | find HEX | time FRAMES', flush=True)
    try:
        for line in sys.stdin:
            fields = line.split()
            if not fields or fields[0].startswith('#'):
                continue
            try:
                cmd = fields[0]
                if fields == ['quit']:
                    break
                if cmd == 'run' and len(fields) == 2:
                    lab.run(int(fields[1]))
                elif cmd == 'hold' and len(fields) == 3:
                    lab.run(int(fields[2]), 1 << rp.BUTTONS[fields[1]])
                elif cmd == 'press' and 2 <= len(fields) <= 4:
                    hold = int(fields[2]) if len(fields) > 2 else 4
                    after = int(fields[3]) if len(fields) > 3 else 20
                    lab.run(hold, 1 << rp.BUTTONS[fields[1]])
                    lab.run(after)
                elif cmd in ('shot', 'dump') and len(fields) == 2:
                    lab.capture(fields[1], cmd == 'dump')
                elif cmd in ('save', 'load') and len(fields) == 2:
                    lab.state(fields[1], cmd == 'load')
                elif cmd == 'reset' and len(fields) == 1:
                    lab.lib.retro_reset()
                elif cmd == 'peek' and len(fields) == 3:
                    print(lab.peek(number(fields[1]), number(fields[2])).hex(' '), flush=True)
                elif cmd == 'poke' and len(fields) == 3:
                    lab.poke(number(fields[1]), bytes.fromhex(fields[2]))
                elif cmd == 'find' and len(fields) == 2:
                    print(' '.join(f'{a:08x}' for a in lab.find(bytes.fromhex(fields[1]))), flush=True)
                elif cmd == 'time' and len(fields) == 2:
                    start = time.monotonic()
                    lab.run(int(fields[1]))
                    print(f'{int(fields[1]) / (time.monotonic() - start):.1f} fps', flush=True)
                else:
                    raise ValueError('Unbekannter Befehl')
                print(f'OK {lab.frames}', flush=True)
            except (ValueError, KeyError, RuntimeError, OSError) as error:
                print(f'Fehler: {error}', flush=True)
    finally:
        lab.close()


if __name__ == '__main__':
    main()
