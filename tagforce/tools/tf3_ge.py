#!/usr/bin/env python3
"""GE display-list research for the TF3 duel screen (separate test states only, lab RAM only).

Loads a test state, runs some frames, then scans the PSP RAM for display-list commands the duel
draws with: projection matrix uploads (0x3E + 16 x 0x3F), viewport (0x42..0x47), offset
(0x4C/0x4D) and through-mode vertex types. Prints where they are and what they hold.
"""
import argparse
import re
import struct
import time
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import runtime_probe as rp  # noqa: E402

PSP = 0x08000000


def f24(arg):
    return struct.unpack('<f', struct.pack('<I', (arg & 0xFFFFFF) << 8))[0]


def scan(ram):
    words = struct.unpack(f'<{len(ram) // 4}I', ram)
    found = []
    for i in range(len(words) - 17):
        w = words[i]
        if w == 0x3E000000 and all(words[i + 1 + k] >> 24 == 0x3F for k in range(16)):
            m = [f24(words[i + 1 + k]) for k in range(16)]
            found.append(('proj', PSP + 4 * i, m))
        elif w >> 24 == 0x42 and words[i + 1] >> 24 == 0x43 and words[i + 2] >> 24 == 0x44:
            vals = [f24(words[i + k]) for k in range(6) if words[i + k] >> 24 == 0x42 + k]
            found.append(('viewport', PSP + 4 * i, vals))
        elif w >> 24 == 0x4C and words[i + 1] >> 24 == 0x4D:
            found.append(('offset', PSP + 4 * i, [(w & 0xFFFFFF) / 16, (words[i + 1] & 0xFFFFFF) / 16]))
    return found


class Lab(rp.Core):
    def ram(self):
        import ctypes as c
        return c.string_at(self.lib.retro_get_memory_data(2), self.lib.retro_get_memory_size(2))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('library', type=Path)
    parser.add_argument('iso', type=Path)
    parser.add_argument('session')
    parser.add_argument('state')
    parser.add_argument('--frames', type=int, default=2)
    parser.add_argument('--dump', action='store_true')
    args = parser.parse_args()
    if not re.fullmatch('[a-zA-Z0-9_-]+', args.session + args.state):
        parser.error('Ungültiger Name')
    output = rp.ROOT / '.local/probe' / args.session
    core = Lab(args.library.resolve(strict=True), args.iso.resolve(strict=True), output,
               (rp.ROOT / 'emulator/assets').resolve(strict=True))
    try:
        core.state(args.state, True)
        for _ in range(args.frames):  # the core applies a loaded state a few frames later
            core.run(1)
            time.sleep(0.05)
        core.save_png(output / f'ge-{args.state}.png')
        ram = core.ram()
        if args.dump:
            (output / f'ge-{args.state}.ram').write_bytes(ram)
        for kind, address, values in scan(ram):
            print(f'{kind:8s} {address:08x} ' + ' '.join(f'{v:.4g}' for v in values))
    finally:
        core.close()


if __name__ == '__main__':
    main()
