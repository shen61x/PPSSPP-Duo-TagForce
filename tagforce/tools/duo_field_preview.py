#!/usr/bin/env python3
"""Simulates the "Duo field" crop of the upper screen like PresentationCommon does.

Input: 480x270 frames of the local libretro lab (PSP rows 1..270, the core's 16:9 crop) or
480x272 PSP frames. Output: PNG at the given screen size with black bars where the image does
not reach, and the measured screen usage. Nearest-neighbour sampling, preview only.
"""
import argparse
import struct
import zlib

CROP = (146, 26, 480, 272)  # x0, y0, x1, y1 in PSP pixels, TagForce3Profile.FIELD_CROP (0.2.3)
WIDE_CROP = (0, 1, 480, 271)  # TagForce3Profile.WIDE_CROP (0.2.4): 480x270 is exactly 16:9


def load(path):
    data = open(path, 'rb').read()
    pos, idat, width, height = 8, b'', 0, 0
    while pos < len(data):
        n, = struct.unpack('>I', data[pos:pos + 4])
        tag, body = data[pos + 4:pos + 8], data[pos + 8:pos + 8 + n]
        pos += 12 + n
        if tag == b'IHDR':
            width, height = struct.unpack('>II', body[:8])
            if body[8] != 8 or body[9] != 2:
                raise ValueError('nur RGB8-PNG ohne Filter')
        elif tag == b'IDAT':
            idat += body
    raw = zlib.decompress(idat)
    stride = width * 3 + 1
    rows = [raw[r * stride + 1:(r + 1) * stride] for r in range(height)]
    return width, height, rows


def save(path, width, rows):
    def chunk(tag, body):
        return struct.pack('>I', len(body)) + tag + body + struct.pack('>I', zlib.crc32(tag + body))
    header = struct.pack('>IIBBBBB', width, len(rows), 8, 2, 0, 0, 0)
    payload = zlib.compress(b''.join(b'\0' + bytes(r) for r in rows))
    open(path, 'wb').write(b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', header) + chunk(b'IDAT', payload) + chunk(b'IEND', b''))


def render(src, out, width, height, crop=True, window=None):
    w, h, rows = load(src)
    offset = 1 if h == 270 else 0  # libretro frame row r is PSP row r + 1
    x0, y0, x1, y1 = window or (CROP if crop else (0, 0, 480, 272))
    cw, ch = x1 - x0, y1 - y0
    ratio, frame = cw / ch, width / height
    out_w, out_h = (width, width / ratio) if ratio > frame else (height * ratio, height)
    left, top = (width - out_w) / 2, (height - out_h) / 2
    lines = []
    for y in range(height):
        line = bytearray(3 * width)
        if top <= y < top + out_h:
            sy = min(h - 1, max(0, int(y0 + (y - top) / out_h * ch) - offset))
            row = rows[sy]
            for x in range(int(left), int(left + out_w)):
                sx = min(479, int(x0 + (x - left) / out_w * cw))
                line[3 * x:3 * x + 3] = row[3 * sx:3 * sx + 3]
        lines.append(line)
    save(out, width, lines)
    return out_w * out_h / (width * height), out_h / ch


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('frame')
    parser.add_argument('out')
    parser.add_argument('--size', default='960x540', help='Ausgabegröße, Thor oben 1920x1080 (16:9)')
    parser.add_argument('--original', action='store_true', help='Originalanzeige ohne Ausschnitt')
    parser.add_argument('--wide', action='store_true', help='16:9-Duo-Spielfeld (0.2.4): Zeilen 1..270')
    args = parser.parse_args()
    width, height = map(int, args.size.split('x'))
    usage, scale = render(args.frame, args.out, width, height, not args.original, WIDE_CROP if args.wide else None)
    print(f'{args.out}: Bildfläche {usage * 100:.1f} %, Skalierung {scale:.2f} Bildschirmpixel je PSP-Pixel')


if __name__ == '__main__':
    main()
