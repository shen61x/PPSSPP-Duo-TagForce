#!/usr/bin/env python3
"""Drive a local PPSSPP libretro core and take read-only PSP RAM samples."""

import argparse
import ctypes as c
import os
from pathlib import Path
import re
import struct
import sys
import zlib

ROOT = Path(__file__).resolve().parents[1]
BUTTONS = dict(cross=0, square=1, select=2, start=3, up=4, down=5,
               left=6, right=7, circle=8, triangle=9, l=10, r=11)
MAX_STATE = 128 * 1024 * 1024


class Game(c.Structure):
    _fields_ = [('path', c.c_char_p), ('data', c.c_void_p),
                ('size', c.c_size_t), ('meta', c.c_char_p)]


class Variable(c.Structure):
    _fields_ = [('key', c.c_char_p), ('value', c.c_char_p)]


class CoreInfo(c.Structure):
    _fields_ = [('name', c.c_char_p), ('version', c.c_char_p), ('extensions', c.c_char_p),
                ('need_fullpath', c.c_bool), ('block_extract', c.c_bool)]


class Core:
    def __init__(self, library, iso, output, assets):
        self.lib = c.CDLL(str(library))
        self.output = output
        self.mask = 0
        self.frames = 0
        self.screen = None
        self.audio = None
        self.stopped = False
        self.directories = {9: os.fsencode(output / 'system'), 31: os.fsencode(output / 'save')}
        for name in self.directories.values():
            Path(os.fsdecode(name)).mkdir(exist_ok=True)
        system = output / 'system' / 'PPSSPP'
        if not system.exists():
            system.symlink_to(assets, target_is_directory=True)
        # PSP system language (libretro option value, e.g. German, English, French, Spanish, Italian).
        language = os.environ.get('TF3_LAB_LANGUAGE', 'German').encode('ascii')
        self.settings = {b'ppsspp_backend': b'none', b'ppsspp_language': language,
                         b'ppsspp_software_rendering': b'enabled'}
        signatures = [
            ('environment', c.c_bool, (c.c_uint, c.c_void_p), self.environment),
            ('video_refresh', None, (c.c_void_p, c.c_uint, c.c_uint, c.c_size_t), self.video),
            ('audio_sample', None, (c.c_int16, c.c_int16), lambda *_: None),
            ('audio_sample_batch', c.c_size_t, (c.c_void_p, c.c_size_t), self.audio_batch),
            ('input_poll', None, (), lambda: None),
            ('input_state', c.c_int16, (c.c_uint, c.c_uint, c.c_uint, c.c_uint), self.input),
        ]
        self.callbacks = []
        for name, result, arguments, method in signatures:
            callback_type = c.CFUNCTYPE(result, *arguments)
            callback = callback_type(method)
            self.callbacks.append(callback)
            setter = getattr(self.lib, 'retro_set_' + name)
            setter.argtypes = [callback_type]
            setter(callback)
        self.lib.retro_load_game.argtypes = [c.POINTER(Game)]
        self.lib.retro_load_game.restype = c.c_bool
        self.lib.retro_serialize_size.restype = c.c_size_t
        for name in ('retro_serialize', 'retro_unserialize'):
            function = getattr(self.lib, name)
            function.argtypes = [c.c_void_p, c.c_size_t]
            function.restype = c.c_bool
        self.lib.retro_get_memory_data.argtypes = [c.c_uint]
        self.lib.retro_get_memory_data.restype = c.c_void_p
        self.lib.retro_get_memory_size.argtypes = [c.c_uint]
        self.lib.retro_get_memory_size.restype = c.c_size_t
        self.lib.retro_get_system_info.argtypes = [c.POINTER(CoreInfo)]
        info = CoreInfo()
        self.lib.retro_get_system_info(c.byref(info))
        print(f'{info.name.decode()} {info.version.decode()}', flush=True)
        self.lib.retro_init()
        if not self.lib.retro_load_game(c.byref(Game(os.fsencode(iso)))):
            self.lib.retro_deinit()
            raise RuntimeError('PPSSPP konnte die ISO nicht öffnen')

    def environment(self, command, data):
        if command in self.directories:
            c.cast(data, c.POINTER(c.c_char_p))[0] = self.directories[command]
            return True
        if command == 15:
            var = Variable.from_address(data)
            value = self.settings.get(var.key)
            if value is not None:
                var.value = value
                return True
        if command in (3, 17):
            c.cast(data, c.POINTER(c.c_bool))[0] = command == 3
            return True
        if command == 7:
            self.stopped = True
            return True
        return command in (10, 32, 37, 51 | 0x10000)

    def audio_batch(self, data, frames):
        # Optional capture of the stereo 16-bit output (44.1 kHz) for audio comparisons.
        if self.audio is not None and data and 0 < frames <= 1 << 16:
            self.audio += c.string_at(data, 4 * frames)
        return frames

    def video(self, pixels, width, height, pitch):
        if pixels and 0 < width <= 1024 and 0 < height <= 1024 and 4 * width <= pitch <= 8192:
            self.screen = width, height, pitch, c.string_at(pixels, pitch * height)

    def input(self, port, device, index, key):
        if port != 0 or device != 1 or index != 0:
            return 0
        return self.mask if key == 256 else int(key < 16 and bool(self.mask & (1 << key)))

    def run(self, frames, mask=0):
        if not 0 <= frames <= 3600:
            raise ValueError('0–3600 Frames je Befehl')
        self.mask = mask
        for _ in range(frames):
            if self.stopped:
                raise RuntimeError('Emulatorlauf wurde beendet')
            self.lib.retro_run()
            self.frames += 1
        self.mask = 0

    def save_png(self, path):
        if self.screen is None:
            raise ValueError('Noch kein Videoframe')
        width, height, pitch, pixels = self.screen
        rows = []
        for start in range(0, height * pitch, pitch):
            row = pixels[start:start + width * 4]
            rgb = bytearray(width * 3)
            rgb[::3], rgb[1::3], rgb[2::3] = row[2::4], row[1::4], row[::4]
            rows.append(b'\0' + rgb)

        def chunk(tag, data):
            return struct.pack('>I', len(data)) + tag + data + struct.pack('>I', zlib.crc32(tag + data))

        header = struct.pack('>IIBBBBB', width, height, 8, 2, 0, 0, 0)
        path.write_bytes(b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', header)
                         + chunk(b'IDAT', zlib.compress(b''.join(rows))) + chunk(b'IEND', b''))

    def capture(self, name, ram):
        if not re.fullmatch('[a-zA-Z0-9_-]+', name):
            raise ValueError('Ungültiger Name für Aufnahme')
        self.save_png(self.output / f'{name}.png')
        if ram:
            address = self.lib.retro_get_memory_data(2)
            size = self.lib.retro_get_memory_size(2)
            if not address or not 0 < size <= 128 * 1024 * 1024:
                raise RuntimeError('PSP System-RAM ist nicht verfügbar')
            (self.output / f'{name}.ram').write_bytes(c.string_at(address, size))

    def state(self, name, load):
        if not re.fullmatch('[a-zA-Z0-9_-]+', name):
            raise ValueError('Ungültiger Name für Testzustand')
        path = self.output / f'{name}.state'
        if load:
            size = path.stat().st_size
            if not 0 < size <= MAX_STATE:
                raise ValueError('Ungültige Größe des Testzustands')
            data = path.read_bytes()
            if not self.lib.retro_unserialize(data, len(data)):
                raise RuntimeError('Testzustand konnte nicht geladen werden')
            return
        size = self.lib.retro_serialize_size()
        if not 0 < size <= MAX_STATE:
            raise RuntimeError('Kein exportierbarer Testzustand')
        data = c.create_string_buffer(size)
        if not self.lib.retro_serialize(data, size):
            raise RuntimeError('Testzustand konnte nicht gespeichert werden')
        with path.open('wb') as target:
            target.write(data)

    def close(self):
        self.lib.retro_unload_game()
        self.lib.retro_deinit()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('library', type=Path)
    parser.add_argument('iso', type=Path)
    parser.add_argument('session')
    parser.add_argument('--assets', type=Path, default=ROOT / 'emulator/assets')
    args = parser.parse_args()
    if not re.fullmatch('[a-zA-Z0-9_-]+', args.session):
        parser.error('Ungültiger Sitzungsname')
    output = ROOT / '.local/probe' / args.session
    output.mkdir(parents=True, exist_ok=True)
    core = Core(args.library.resolve(strict=True), args.iso.resolve(strict=True), output,
                args.assets.resolve(strict=True))
    try:
        print('Befehle: run FRAMES | hold TASTE FRAMES | shot NAME | dump NAME | save NAME | load NAME | reset | quit', flush=True)
        for line in sys.stdin:
            fields = line.split()
            if not fields:
                continue
            try:
                if fields == ['quit']:
                    break
                if fields[0] == 'run' and len(fields) == 2:
                    core.run(int(fields[1]))
                elif fields[0] == 'hold' and len(fields) == 3:
                    core.run(int(fields[2]), 1 << BUTTONS[fields[1]])
                elif fields[0] in ('shot', 'dump') and len(fields) == 2:
                    core.capture(fields[1], fields[0] == 'dump')
                elif fields[0] in ('save', 'load') and len(fields) == 2:
                    core.state(fields[1], fields[0] == 'load')
                elif fields == ['reset']:
                    core.lib.retro_reset()
                else:
                    raise ValueError('Unbekannter Befehl')
                print(f'OK {core.frames}', flush=True)
            except (ValueError, KeyError, RuntimeError, OSError) as error:
                print(f'Fehler: {error}', flush=True)
    finally:
        core.close()


if __name__ == '__main__':
    main()
