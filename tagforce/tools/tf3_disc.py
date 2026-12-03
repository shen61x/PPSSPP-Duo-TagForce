#!/usr/bin/env python3
"""Read Tag Force 3 ISO9660 metadata and stage only the required local disc files."""

import argparse
from dataclasses import dataclass
import hashlib
import json
from pathlib import Path
import re
import struct

ROOT = Path(__file__).resolve().parents[1]
SECTOR = 2048
SFO = 'PSP_GAME/PARAM.SFO'
BOOT = 'PSP_GAME/SYSDIR/BOOT.BIN'
CARDS = tuple(f'PSP_GAME/USRDIR/duelsys/cardinfo_{language}.ehp' for language in ('ger', 'eng', 'fra', 'ita', 'spa'))
HD = 'PSP_GAME/USRDIR/card/cardj_a.cip'
MODULES = ('rel_duel_draw.prx', 'rel_duel_eng.prx', 'rel_duel_mgr.prx', 'rel_shop.prx')
# Result banners (duel_win10/lose10/draw10.ehf) per game language, for `tf3_wide.py check`.
BANNERS = tuple(f'PSP_GAME/USRDIR/duel/basic_l_{language}.ehp' for language in ('eng', 'fra', 'ger', 'ita', 'spa'))
# Card album: its dmy_card00.gim is the card back of the main menu (TagForce3DeckTest).
ALBUM = 'PSP_GAME/USRDIR/database/cardalbum.ehp'


@dataclass(frozen=True)
class Extent:
    position: int
    length: int
    directory: bool


class Disc:
    def __init__(self, stream):
        self.stream = stream
        stream.seek(0, 2)
        self.size = stream.tell()
        for sector in range(16, 64):
            descriptor = self.read(sector * SECTOR, SECTOR)
            if descriptor[1:7] != b'CD001\x01':
                raise ValueError('Ungültiger ISO9660-Deskriptor')
            if descriptor[0] == 1:
                if both(descriptor, 128, 2) != SECTOR:
                    raise ValueError('Unerwartete ISO-Blockgröße')
                self.root, _ = self.record(descriptor[156:])
                return
            if descriptor[0] == 255:
                break
        raise ValueError('Kein primärer ISO9660-Deskriptor')

    def read(self, start, count):
        if not 0 <= start <= self.size or not 0 <= count <= self.size - start:
            raise ValueError('Lesebereich liegt außerhalb der ISO')
        self.stream.seek(start)
        data = self.stream.read(count)
        if len(data) != count:
            raise ValueError('Unvollständiger ISO-Lesezugriff')
        return data

    def record(self, record):
        if len(record) < 34 or record[0] < 34 or record[0] > len(record):
            raise ValueError('Ungültiger ISO-Verzeichniseintrag')
        if record[25] & 128 or record[1] or record[26] or record[27]:
            raise ValueError('ISO-Eintrag hat eine nicht unterstützte Extent-Variante')
        length = both(record, 10, 4)
        position = both(record, 2, 4) * SECTOR
        if position > self.size or length > self.size - position or record[32] > record[0] - 33:
            raise ValueError('ISO-Verzeichniseintrag liegt außerhalb seines Bereichs')
        name = record[33:33 + record[32]].decode('ascii').split(';', 1)[0]
        return Extent(position, length, bool(record[25] & 2)), name

    def entries(self, directory):
        if not directory.directory or directory.length > 8 * 1024 * 1024:
            raise ValueError('Ungültiges ISO-Verzeichnis')
        contents = self.read(directory.position, directory.length)
        entries = {}
        cursor = 0
        while cursor < len(contents):
            count = contents[cursor]
            if count == 0:
                cursor = (cursor // SECTOR + 1) * SECTOR
                continue
            entry, name = self.record(contents[cursor:cursor + count])
            if name not in ('\0', '\x01'):
                key = name.casefold()
                if key in entries:
                    raise ValueError('Mehrdeutiger ISO-Dateiname')
                entries[key] = entry
            cursor += count
        return entries

    def find(self, path):
        extent = self.root
        for name in path.split('/'):
            extent = self.entries(extent)[name.casefold()]
        return extent

    def file(self, path, max_size):
        extent = self.find(path)
        if extent.directory or extent.length > max_size:
            raise ValueError(f'Unerwartete Größe für {path}')
        return self.read(extent.position, extent.length)


def both(data, start, width):
    little = int.from_bytes(data[start:start + width], 'little')
    big = int.from_bytes(data[start + width:start + 2 * width], 'big')
    if little != big:
        raise ValueError('Widersprüchliche ISO9660-Größenangabe')
    return little


def sfo(data):
    magic, _, names, values, count = struct.unpack_from('<4s4I', data)
    if magic != b'\0PSF' or not 20 + 16 * count <= names <= values <= len(data):
        raise ValueError('Ungültiges PARAM.SFO')
    result = {}
    for i in range(count):
        name, kind, used, reserved, position = struct.unpack_from('<HHIII', data, 20 + 16 * i)
        if not names + name < values or used > reserved or values + position + reserved > len(data):
            raise ValueError('Ungültiger PARAM.SFO-Eintrag')
        end = data.index(0, names + name, values)
        key = data[names + name:end].decode('ascii')
        raw = data[values + position:values + position + used]
        if kind == 0x0404 and len(raw) == 4:
            result[key] = int.from_bytes(raw, 'little')
        elif kind == 0x0204:
            result[key] = raw.rstrip(b'\0').decode('utf-8')
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('iso', type=Path)
    parser.add_argument('--stage', action='store_true', help='kopiert benötigte kleine Dateien nach .local/disc/')
    args = parser.parse_args()
    with args.iso.open('rb') as stream:
        disc = Disc(stream)
        info = sfo(disc.file(SFO, 16384))
        print(json.dumps({key: info.get(key) for key in ('DISC_ID', 'DISC_VERSION', 'TITLE', 'PSP_SYSTEM_VER')},
                         ensure_ascii=False, indent=2))
        print('Sprachen:', ', '.join(sorted(name[9:-4] for name in disc.entries(disc.find('PSP_GAME/USRDIR/duelsys'))
                                             if re.fullmatch(r'cardinfo_[a-z]{3}\.ehp', name))))
        if (info.get('DISC_ID'), info.get('DISC_VERSION')) != ('ULES01183', '1.02'):
            parser.error('Dieser Build ist für ULES01183 1.02 vorgesehen')
        hd = disc.find(HD)
        print(f'HD-Archiv: {HD}, {hd.length} Byte bei ISO-Offset {hd.position}')
        for path in (SFO, BOOT, *CARDS, *(f'PSP_GAME/USRDIR/gmodule/{name}' for name in MODULES), *BANNERS, ALBUM):
            data = disc.file(path, 4 * 1024 * 1024)
            print(f'{Path(path).name} {len(data)} {hashlib.sha256(data).hexdigest()}')
            if args.stage:
                output = ROOT / '.local/disc'
                output.mkdir(parents=True, exist_ok=True)
                (output / Path(path).name).write_bytes(data)
        if args.stage:
            (output / 'hd-extent.txt').write_text(f'{hd.position} {hd.length}\n', encoding='ascii')
            # Index of the HD archive (TagForce3Data.ART_INDEX_SIZE bytes, no pictures) for the host tests.
            (output / 'cardj_a.index').write_bytes(disc.read(hd.position, 0x88B0))


if __name__ == '__main__':
    main()
