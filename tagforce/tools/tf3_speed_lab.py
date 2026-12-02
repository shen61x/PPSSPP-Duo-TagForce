#!/usr/bin/env python3
"""Lab run of the duel speed (separate test states only, lab RAM only).

Replays what the emulator does with the speed patch set (android/jni/DuoBridge.cpp): the BOOT frame
pacing words from tools/tf3_speed.py are written while the duel manager module is loaded (the
set's guard) and the originals come back when it is gone. The libretro lab core runs a JIT that
does not see code written from outside, so after a code change the state is saved and loaded again.

Inputs are given in game frames (the counter at BOOT+0x11E9B4), not in vblanks, so every speed
sees the same input on the same game frame. At every game frame divisible by --check the run
hashes the memory of the three duel modules and records the HUD fields; runs at different speeds
are identical when these rows are. Also records how many vblanks (60 per second) each checkpoint
took, the picture at --shot frames, and with --audio the sound output as a WAV file.
"""
import argparse
import csv
import ctypes as c
import hashlib
import os
import re
import struct
import sys
import time
import wave
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import runtime_probe as rp  # noqa: E402
import tf3_speed  # noqa: E402
import tf3_wide_lab as wl  # noqa: E402

PSP = 0x08000000
COUNTER = tf3_speed.BASE + tf3_speed.STATE + 12
MODULES = {'mgr': ('rel_duel_mgr.prx', b'modduel_mgr\0'), 'eng': ('rel_duel_eng.prx', b'modduel_eng\0'),
           'draw': ('rel_duel_draw.prx', b'modduel_draw\0')}
GUARD = 'mgr'
HUD = {'lp_own': 0xA6E40, 'lp_opp': 0xA6E44, 'side': 0xA6E60, 'phase': 0xA6E6C, 'card': 0x959A0}
TURN = 0x24BDE0
SEED_LOAD = 0x10358  # modduel_mgr: lw a0, 392(s1), the seed passed to the engine (eng export at +0x478)
SEED_LOAD_WORD = 0x8E240188
RNG = 0x24BDCC  # duel engine random state (MSVC LCG at eng+0x1E90AC); seeded per duel from eng+0x221590


def prx_info(path):
    """(module info offset, memory size) of a staged PRX."""
    data = path.read_bytes()
    ph, = struct.unpack_from('<I', data, 28)
    _, offset, _, paddr, _, memsz = struct.unpack_from('<6I', data, ph)
    return (paddr & 0x7FFFFFFF) - offset, memsz


def locate(blob, name, info, size):
    """Base (PSP address) of a loaded module by its module info name, or None."""
    found = None
    pos = blob.find(name)
    while pos >= 0:
        base = pos - info - 4
        if base >= 0x00800000 and base + size <= len(blob):
            if found is not None:
                return None
            found = PSP + base
        pos = blob.find(name, pos + 1)
    return found


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('library', type=Path)
    parser.add_argument('iso', type=Path)
    parser.add_argument('session')
    parser.add_argument('state')
    parser.add_argument('frames', type=int, help='Spielframes')
    parser.add_argument('--speed', type=int, default=1, choices=(1, 2, 4))
    parser.add_argument('--name', default='')
    parser.add_argument('--press', action='append', default=[], help='SPIELFRAME:TASTE:SPIELFRAMES')
    parser.add_argument('--auto-from', type=int, default=0, help='--auto erst ab SPIELFRAME')
    parser.add_argument('--switch', action='append', default=[], help='SPIELFRAME:STUFE (Umschalten im Lauf)')
    parser.add_argument('--auto', help='TASTE:PRÜFPUNKTE – drücken, wenn die Duell-Engine so viele Prüfpunkte '
                        'unverändert war (wartet auf den Spieler); unabhängig von Ladezeiten')
    parser.add_argument('--check', type=int, default=12, help='Prüfpunkt alle N Spielframes')
    parser.add_argument('--shot', type=int, action='append', default=[], help='Bild bei SPIELFRAME')
    parser.add_argument('--audio', action='store_true', help='Tonausgabe als WAV sichern')
    parser.add_argument('--dump', type=int, action='append', default=[], help='Duellmodule bei SPIELFRAME sichern (nur lokal)')
    parser.add_argument('--vblanks', type=int, default=200000, help='Obergrenze Vblanks')
    parser.add_argument('--save-at', action='append', default=[], help='SPIELFRAME:NAME – Testzustand sichern (Labor)')
    parser.add_argument('--dt', type=float, help='Labor: Zeitschritt-Konstanten (draw+0x8645C, mgr+0x1E0FC, sonst 1/30 s) setzen')
    parser.add_argument('--seed', type=lambda t: int(t, 0), help='Labor: feste Duell-Saat 0..0x7FFF statt der zeitabhängigen')
    parser.add_argument('--images', action='store_true', help='Bildwechsel je Vblank zählen (CSV images)')
    parser.add_argument('--fps60', action='store_true', help='bei 2× und 4×: jedes Spielbild zeigen (60 fps)')
    parser.add_argument('--wide', action='store_true', help='zusätzlich das 16:9-Spielfeld (tools/tf3_wide.py)')
    parser.add_argument('--no-guard', action='store_true', help='Patch auch ohne Duellmodul (Labortest)')
    args = parser.parse_args()
    if not re.fullmatch('[a-zA-Z0-9_-]*', args.session + args.state + args.name):
        parser.error('Ungültiger Name')
    root = rp.ROOT
    output = root / '.local/probe' / args.session
    disc = root / '.local/disc'
    boot = (disc / 'BOOT.BIN').read_bytes()
    offsets, originals, replacements = tf3_speed.sites(boot)
    infos = {k: (n, *prx_info(disc / f)) for k, (f, n) in MODULES.items()}
    wide_sets = None
    if args.wide:
        import tf3_wide
        draw = (disc / 'rel_duel_draw.prx').read_bytes()
        wide_sets = [('code', tf3_wide.table(draw))] + [(n, [(p, o, a, b) for p, o, a, b, _ in rs])
                                                       for n, rs in tf3_wide.LAYOUTS.items()]
    presses = []
    for spec in args.press:
        frame, key, hold = spec.split(':')
        presses.append((int(frame), 1 << rp.BUTTONS[key], int(hold)))
    switches = sorted((int(f), int(s)) for f, s in (x.split(':') for x in args.switch))
    def variant(n):
        return f'{n}f' if args.fps60 and n in tf3_speed.FPS60 else n

    lab = wl.Lab(args.library.resolve(strict=True), args.iso.resolve(strict=True), output,
                 (root / 'emulator/assets').resolve(strict=True))
    tag = f'speed-{args.state}-x{args.speed}{args.name}'
    speed = args.speed
    flush = f'speedflush_{args.state}{args.name}_x{args.speed}_{os.getpid()}'.replace('-', '_')  # one per run
    try:
        lab.state(args.state, True)
        time.sleep(0.5)  # the core applies a loaded state asynchronously
        lab.run(1)
        if args.audio:
            # Same start for every speed: apply the wanted words and flush once, then record.
            blob = lab.blob()
            info = infos[GUARD]
            if speed > 1 and (args.no_guard or locate(blob, info[0], info[1], info[2]) is not None):
                for o, w in zip(offsets, replacements[variant(speed)]):
                    lab.w32(tf3_speed.BASE + o, w)
            lab.state(flush, False)
            lab.state(flush, True)
            time.sleep(0.5)
            lab.audio = bytearray()
        first = lab.r32(COUNTER)
        start = first - first % 12  # frame numbers follow the counter modulo 12 (= every speed's period)
        rows, shots, vblank, applied = [], set(args.shot), 0, None
        next_check = 0
        auto_key, auto_idle = (args.auto.split(':') if args.auto else (None, 0))
        auto_idle, idle, last_eng, auto_until = int(auto_idle), 0, None, -1
        auto_log = []
        events, last_event = [], None
        image_rows, last_image = [], None
        bases, scanned = {}, -10**9

        def still(k):
            # The cached base still holds the module's name (cheap check every vblank).
            base, (n, info, _) = bases.get(k), infos[k]
            a, _ = lab.ram()
            return base is not None and c.string_at(a + base - PSP + info + 4, len(n)) == n

        while vblank < args.vblanks:
            frame = lab.r32(COUNTER) - start
            while switches and frame >= switches[0][0]:
                speed = switches.pop(0)[1]
            checkpoint = frame >= next_check
            if checkpoint or not all(still(k) for k in infos) and vblank - scanned >= 30:
                blob = lab.blob()
                bases = {k: locate(blob, n, info, size) for k, (n, info, size) in infos.items()}
                scanned = vblank
            if wide_sets and still('draw'):
                _, wrote = wl.reconcile(lab, bases['draw'] - PSP, wide_sets, True)
                if wrote:
                    lab.state(flush, False)
                    lab.state(flush, True)
                    time.sleep(0.5)
                    continue
            if args.dt is not None:
                want_dt = struct.unpack('<I', struct.pack('<f', args.dt))[0]
                for k, off in (('draw', 0x8645C), ('mgr', 0x1E0FC)):
                    if still(k) and lab.r32(bases[k] + off) == 0x3D088889:
                        lab.w32(bases[k] + off, want_dt)
            if args.seed is not None and still('mgr'):
                at = bases['mgr'] + SEED_LOAD
                if lab.r32(at) == SEED_LOAD_WORD:
                    lab.w32(at, 0x24040000 | (args.seed & 0x7FFF))  # addiu a0, zero, seed
                    lab.state(flush, False)
                    lab.state(flush, True)
                    time.sleep(0.5)
                    continue
            want = speed > 1 and (args.no_guard or bases[GUARD] is not None)
            words = replacements[variant(speed)] if want else originals
            current = [lab.r32(tf3_speed.BASE + o) for o in offsets]
            known = set(originals) | {w for ws in replacements.values() for w in ws}
            if current != words:
                if any(c not in known and c != o for c, o in zip(current, originals)):
                    raise SystemExit(f'Fremder Code in BOOT bei Spielframe {frame}')
                for o, w in zip(offsets, words):
                    lab.w32(tf3_speed.BASE + o, w)
                lab.state(flush, False)
                lab.state(flush, True)
                time.sleep(0.5)
                applied = speed if want else 1
                continue
            if applied is None:
                applied = speed if want else 1
            while frame >= next_check:
                if frame == next_check:
                    digest = {}
                    for k, base in bases.items():
                        if base is None:
                            digest[k] = '-'
                        else:
                            size = infos[k][2]
                            digest[k] = hashlib.sha1(blob[base - PSP:base - PSP + size]).hexdigest()[:12]
                    hud = {}
                    if bases['draw'] is not None:
                        for k, off in HUD.items():
                            hud[k] = struct.unpack_from('<i', blob, bases['draw'] - PSP + off)[0]
                    if bases['eng'] is not None:
                        hud['turn'] = 1 + struct.unpack_from('<i', blob, bases['eng'] - PSP + TURN)[0]
                    if frame in args.dump:
                        for k, base in bases.items():
                            if base is not None:
                                (output / f'{tag}-{frame}-{k}.bin').write_bytes(blob[base - PSP:base - PSP + infos[k][2]])
                    if auto_key:
                        idle = idle + 1 if digest['eng'] == last_eng and digest['eng'] != '-' else 0
                        last_eng = digest['eng']
                        if idle >= auto_idle and frame >= auto_until and frame >= args.auto_from:
                            auto_until = frame + 4
                            idle = 0
                            auto_log.append(frame)
                    rows.append([frame, vblank, applied, digest['mgr'], digest['eng'], digest['draw'],
                                 *(hud.get(k, '') for k in (*HUD, 'turn'))])
                else:
                    rows.append([next_check, vblank, applied, 'skipped', '', '', '', '', '', '', '', ''])
                    if auto_key and next_check + args.check > frame:
                        # Late sample (this pacing never stops exactly on the checkpoint): the idle
                        # detection still counts it, so presses keep following the game's waits.
                        e = bases['eng']
                        eng = hashlib.sha1(blob[e - PSP:e - PSP + infos['eng'][2]]).hexdigest()[:12] if e else '-'
                        idle = idle + 1 if eng == last_eng and eng != '-' else 0
                        last_eng = eng
                        if idle >= auto_idle and frame >= auto_until and frame >= args.auto_from:
                            auto_until = frame + 4
                            idle = 0
                            auto_log.append(frame)
                next_check += args.check
            if still('eng') and still('draw'):
                d, e = bases['draw'], bases['eng']
                event = (*(lab.r32(d + HUD[k]) for k in ('lp_own', 'lp_opp', 'phase', 'side')),
                         1 + lab.r32(e + TURN), lab.r32(e + RNG))
            else:
                event = None
            if event != last_event:
                events.append([frame, vblank, *(event or ('',) * 6)])
                last_event = event
            for spec in list(args.save_at):
                at, name = spec.split(':')
                if frame >= int(at) and re.fullmatch('[a-zA-Z0-9_]+', name):
                    lab.state(name, False)
                    args.save_at.remove(spec)
            if frame >= args.frames:
                break
            for f in sorted(shots):
                if frame >= f:
                    lab.save_png(output / f'{tag}-{f}.png')
                    shots.discard(f)
            mask = 0
            for p, button, hold in presses:
                if p <= frame < p + hold:
                    mask |= button
            if auto_key and frame < auto_until:
                mask |= 1 << rp.BUTTONS[auto_key]
            lab.run(1, mask)
            vblank += 1
            if args.images and lab.screen is not None:
                h = hashlib.sha1(lab.screen[3]).digest()
                image_rows.append([vblank, frame, int(h != last_image), int(bool(want))])
                last_image = h
        with (output / f'{tag}.csv').open('w', newline='') as f:
            w = csv.writer(f)
            w.writerow(['frame', 'vblank', 'speed', 'mgr', 'eng', 'draw', *HUD, 'turn'])
            w.writerows(rows)
        with (output / f'{tag}.events.csv').open('w', newline='') as f:
            w = csv.writer(f)
            w.writerow(['frame', 'vblank', 'lp_own', 'lp_opp', 'phase', 'side', 'turn', 'rng'])
            w.writerows(events)
        if args.images:
            with (output / f'{tag}.images.csv').open('w', newline='') as f:
                w = csv.writer(f)
                w.writerow(['vblank', 'frame', 'new_image', 'patched'])
                w.writerows(image_rows)
        if args.audio:
            with wave.open(str(output / f'{tag}.wav'), 'wb') as wav:
                wav.setnchannels(2)
                wav.setsampwidth(2)
                wav.setframerate(44100)
                wav.writeframes(bytes(lab.audio))
        if auto_key:
            (output / f'{tag}.auto').write_text(' '.join(map(str, auto_log)) + '\n')
        print(f'{output / tag}.csv frames={frame} vblanks={vblank}')
    finally:
        lab.close()
        (output / f'{flush}.state').unlink(missing_ok=True)  # this run's own flush state


if __name__ == '__main__':
    main()
