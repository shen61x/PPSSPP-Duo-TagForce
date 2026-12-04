# Licenses, notices and game data

## License of this fork

PPSSPP is licensed under the GNU General Public License version 2 or (at your option) any later version; PPSSPP-Duo keeps that license. TagForce-Duo does the same: all new source files carry `SPDX-License-Identifier: GPL-2.0-or-later` and name the TagForce-Duo contributors. Nothing in this fork changes the license of upstream files.

## Obligations and how they are met

| Obligation (GPL-2.0-or-later) | How |
|---|---|
| Keep copyright notices and the license | `LICENSE.TXT` (including the separate PSPSDK notices) and all upstream file headers are unchanged. |
| Mark modifications | Every change is in commits on top of `duo-v0.13.0` with the TagForce-Duo name; new files have their own notice; `tagforce/CHANGELOG.md` lists the changes per version. |
| Complete corresponding source for every APK | Each release names its tag and the exact source tree; the tag is in this repository and GitHub attaches source archives. Submodules are pinned by the upstream commit. |
| Scripts used to build | `tagforce/BUILDING.md`, `tagforce/tools/build-fedora.sh` and the Gradle files in the repository. |
| Same license for the combined work | The APK is distributed under GPL-2.0-or-later; it is free of charge and comes without warranty. |

Third-party components inside the APK (for example FFmpeg, glslang, SPIRV-Cross, zstd, libchdr, rcheevos, Lua) come from the upstream submodules with their own license files in `ext/` and `ffmpeg/`; TagForce-Duo adds none.

## Outside sources

- **ygotfToolkit** (eireetm): its public format documentation helped to understand Tag Force file formats. It has no license file, so **no code** from it is used; the Java parsers were written from the format descriptions and own measurements.
- **PokéDaisy** (GPL-3.0): looked at as an example of a dual-screen companion. **No code** is used, so its attribution requirement does not apply; it is named here for transparency.

## Game data and trademarks

- The emulator license covers software only. Game code, music, card art, card texts and other game data belong to their owners. This repository and the APK contain **no** game files, extracted card art or texts, saves, save states or memory dumps. The app reads card data from the player's own disc at runtime and does not store it.
- The GX design (0.6.0) adds no image, font or icon files: frames, gradients and light effects are drawn by the app's own code; fonts are Android's system fonts. The main menu's portrait of Jaden Yuki (`title_menu/title_menu_e.ehp`, `main_title00018.gim`) and the card backs (`database/cardalbum.ehp`, `dmy_card00.gim`) are read from the player's own disc at runtime, held in memory only and never stored or distributed. The design mock-up used during development and previews containing disc graphics are not part of this repository.
- A few original instruction words of the game's code are part of the source (`TagForce3Profile.java`) so that the emulator can check the exact game version before it changes anything; they are needed for that check and patch, like PPSSPP's own compatibility fixes.
- Yu-Gi-Oh!, Tag Force and Konami are trademarks of Konami. PSP is a trademark of Sony Interactive Entertainment. AYN and Thor are trademarks of their owner. PPSSPP is the name of Henrik Rydgård's emulator. TagForce-Duo is not affiliated with any of them. The app keeps the label "PPSSPP-Duo" and the original PPSSPP icon from the GPL sources of the upstream projects; it uses its own application id so it never replaces PPSSPP or PPSSPP-Duo.

## Screenshots

`tagforce/screenshots/` holds screenshots of the app running on a device, used on the project page to illustrate the software. The game graphics visible in them belong to their rights holders; they are not licensed under the GPL with this project and are not part of the APK. No game resources were extracted for them; they are unedited screen captures with all metadata removed.

German research notes on licenses and sources: `docs/LIZENZEN.de.md`.
