#!/usr/bin/env python3
"""Replays the native Duo field crop rule (DuoBridge UpdateCrop) on frame-by-frame lab traces.

Model (lab): the picture shown at frame n reflects the layer flags of frame n - 6. On the device the
crop decided after frame k is used for the picture of frame k + 1, so a window of sample ages
[near, far] = [4, 6] turns the crop on one frame before the field and off one frame after it.
Reports, per trace, frames where the field is visible without crop (a visible jump) and frames
cropped without field (scene or black frames, usually invisible), plus every crop switch.
"""
import csv
import sys

MASK, VALUE, NEAR, FAR = 0x0F, 0x07, 4, 6


def replay(rows):
    history, samples, shown = 0, 0, False
    crop_for_next = []
    for r in rows:
        flags = r['flags']
        show = bool(flags) and (int(flags, 16) & MASK) == VALUE
        history = ((history << 1) | int(show)) & 0xFFFF
        samples = min(samples + 1, 16)
        far = min(FAR, samples - 1)
        near = 0 if samples - 1 < FAR else NEAR
        window = ((1 << (far - near + 1)) - 1) << near
        shown = (history & window) != 0
        crop_for_next.append(shown)
    return [False] + crop_for_next[:-1]  # crop used for the picture of each frame


def main():
    for path in sys.argv[1:]:
        rows = list(csv.DictReader(open(path)))
        crop = replay(rows)
        field = [r['field_visible'] == 'True' for r in rows]
        bad = [i for i in range(len(rows)) if field[i] and not crop[i]]
        extra = [i for i in range(len(rows)) if crop[i] and not field[i]]
        switches = [(i, crop[i]) for i in range(1, len(rows)) if crop[i] != crop[i - 1]]
        print(f'{path}: {len(rows)} Frames, Feld ohne Ausschnitt: {bad[:20]}{"…" if len(bad) > 20 else ""} '
              f'({len(bad)}), Ausschnitt ohne erkanntes Feld: {len(extra)}, Umschaltungen: {switches}')


if __name__ == '__main__':
    main()
