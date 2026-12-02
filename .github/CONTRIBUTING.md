# Contributing to TagForce-Duo

Thanks for helping. TagForce-Duo is an unofficial fork of [PPSSPP-Duo](https://github.com/mkaflowski/PPSSPP-Duo) with a companion for Yu-Gi-Oh! GX Tag Force 3 (EU, `ULES01183`). Issues and pull requests in English or German are welcome.

## Where things are

| Path | Content |
|---|---|
| `android/src/org/ppsspp/ppsspp/duo/games/tagforce/` | The Tag Force 3 mod (Java): data parsers, views, game aids, deck recipes |
| `android/jni/DuoBridge.cpp`, `DuoPatch.h`, `DuoCrop.h`, `Core/HLE/sceUtility.cpp` | Emulator hooks used by the mod |
| `android/duo/`, `android/build.gradle.kts` | The separate APK `org.tagforceduo.android` |
| `tagforce/` | Changelog, roadmap, build and release guides, analysis (German), Cocoon files, tools and tests |

Everything else is upstream PPSSPP-Duo / PPSSPP. Please keep changes there small and send fixes that are not specific to Tag Force 3 to the upstream projects as well.

## Rules

- **Never commit game data**: no ISO/CSO, no files extracted from a disc (card art, card text, PRX, EHP, CIP, GIM, BOOT.BIN), no saves, save states or RAM dumps, no screenshots showing game graphics. Tests use synthetic data or read the developer's own disc from a local folder.
- No keys, passwords, tokens, personal data or local paths. Run `python3 tagforce/tools/check-publication.py .` before opening a pull request.
- Memory addresses and file formats need evidence: say whether a statement comes from the source code, the game's code, an outside report or your own measurement, and with which test state.
- Writing game memory only on an explicit user action, with compare-and-set (`patchModuleMemory`), and only where a lab test proved it: write, save in the game, cold start, load, compare, plus a control run without the change.
- New source files: `// SPDX-License-Identifier: GPL-2.0-or-later` and a copyright line naming the TagForce-Duo contributors. Keep existing notices.
- UI on the lower screen only; texts in English and German (`android/res/values*/tagforce3.xml`).

## Tests

```bash
tagforce/tools/ci-tests.sh            # host tests without game data, as in GitHub Actions
```

With your own disc you can run more tests locally; see `tagforce/README.md`.

## Pull requests

One topic per pull request, a short description of what changed and how it was tested (host tests, lab, device). Mention the device and Android version for device tests.
