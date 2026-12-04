# TagForce-Duo

[![Join the TagForce-Duo Discord](https://img.shields.io/badge/Discord-Join%20the%20community-5865F2?logo=discord&logoColor=white)](https://discord.gg/vNsvQrNj6F)

**A dual-screen companion for Yu-Gi-Oh! GX Tag Force 3 on Android handhelds**, built as an unofficial fork of [PPSSPP-Duo](https://github.com/mkaflowski/PPSSPP-Duo), which itself is based on the [PPSSPP](https://github.com/hrydgard/ppsspp) PSP emulator.

The PSP game runs unchanged on the upper screen. The lower screen shows what the game knows but shows only small or not at all: the selected card with its full text and HD artwork from your own disc, both players' life points, turn and phase, a deck recipe browser and a set of optional game aids.

> **Unofficial project.** TagForce-Duo is not affiliated with, endorsed by or supported by the PPSSPP project, PPSSPP-Duo, Konami or AYN. Please do not report TagForce-Duo problems to PPSSPP or PPSSPP-Duo. Yu-Gi-Oh! and Tag Force are trademarks of their respective owners.
>
> **No game files are included.** You need your own copy of the game (see [Supported game](#supported-game)). The app reads card art and text from that copy at runtime and stores nothing extra.

Deutsche Fassung: [README.de.md](README.de.md)

## Community & Support

[Join the official TagForce-Duo Discord](https://discord.gg/vNsvQrNj6F) to get help in `#help` or talk with other players.

- **Bug Reports** in `#bug-reports`. Include your TagForce-Duo version, device and steps to reproduce.
- **Feature Requests** in `#feature-requests`. Describe the change and how you would use it.
- **Translation Feedback** in `#translation-feedback`. Include the language, screen and text in question.
- **Deck Sharing** in `#deck-sharing`. Share deck lists and discuss strategies.

## Screenshots

<p align="center">
  <img src="../tagforce/screenshots/duel-hd-card-view.png" width="480" alt="Duel on the AYN Thor: the duel field in 16:9 on the upper screen, the selected card with HD artwork and full text on the lower screen">
</p>
<p align="center"><sub><b>Duel view.</b> Upper screen: the game draws the duel field itself in true 16:9. Lower screen: the selected card with HD artwork and its full text from your own disc, both life points, turn and phase. Duel speed 2× with 60 FPS.</sub></p>

<table>
  <tr>
    <td width="50%" align="center"><img src="../tagforce/screenshots/deck-recipes-characters.png" width="380" alt="Deck recipes grouped by character, with a preview of Jaden Yuki and a status line after a deck takeover"></td>
    <td width="50%" align="center"><img src="../tagforce/screenshots/deck-recipes-deck-list.png" width="380" alt="The ten decks of Jaden Yuki as a card grid with a deck preview"></td>
  </tr>
  <tr>
    <td valign="top"><sub><b>Deck recipes by character.</b> The game's recipes with a preview of each character. The status line at the bottom confirms a <b>deck takeover</b>: "Jaden Yuki 10" became the current deck and the previous deck was saved to recipe slot 5.</sub></td>
    <td valign="top"><sub><b>Decks of a character.</b> Card art grid, main/extra/side deck sizes, monster, spell and trap counts and how many of the cards you already own. Upper screen: the story mode field (here with the game aid "DP to maximum").</sub></td>
  </tr>
</table>

<sub>Screenshots of TagForce-Duo 0.3.2 on the AYN Thor with the German interface. The game graphics visible in them belong to their rights holders and are shown only to illustrate the software; they are not part of this repository's software or of the APK, which contain no game files.</sub>

## Status

| Version | State |
|---|---|
| **0.6.0** | Current release, **not yet tested on the device** (published before the device test): GX design for the lower screen (main menu with Jaden Yuki from your own disc's title screen, settings, deck recipes). |
| 0.5.0 | Previous release, tested on the AYN Thor: built-in updater (update from 0.4.0, GitHub check, downgrade protection, full update between two test versions). |
| 0.4.0 | Previous release, tested on the AYN Thor (five European languages, Auto mode, kept language choice). |
| 0.3.2 | Release with deck takeover and missing cards (lab-tested). |
| 0.3.1 | Tested on the AYN Thor; not published as a GitHub release. |

Changes per version: [CHANGELOG](https://github.com/shen61x/PPSSPP-Duo-TagForce/blob/main/tagforce/CHANGELOG.md) · Plans: [ROADMAP](https://github.com/shen61x/PPSSPP-Duo-TagForce/blob/main/tagforce/ROADMAP.md)

## Supported devices

- Dual-screen Android handhelds supported by PPSSPP-Duo. **Tested on the AYN Thor only.**
- Android 8.0 (API 26) or newer, 64-bit ARM (`arm64-v8a`). No other ABIs are built.
- The app installs as `org.tagforceduo.android` with its own storage, next to PPSSPP and PPSSPP-Duo (which stay untouched). The launcher name is "PPSSPP-Duo" with the original PPSSPP icon.

## Supported game

| Game | Region | ID | Disc version |
|---|---|---|---|
| Yu-Gi-Oh! GX Tag Force 3 | Europe | `ULES01183` | 1.02 |

The mod checks game ID, disc version and a fingerprint of the disc's main program before it reads or patches anything. Other regions or versions are not recognised; the emulator then runs them like PPSSPP-Duo. The other PPSSPP-Duo mods of the upstream project stay in the code but are not tested by this fork.

You need your own disc image (ISO or CSO) of the game, dumped from a disc you own. This project does not provide, link to or help obtain game files.

## Features

All features below are implemented and were tested on the AYN Thor (with version 0.3.1, the languages with 0.4.0, the updater with 0.5.0) unless marked otherwise. Game aids are **off by default**.

**Lower screen during a duel**
- Life points of both sides, turn, phase and active side.
- The selected visible card: name, level, attribute, type, current ATK/DEF on the field, HD artwork and full card text from your disc, in the game's language (see [Languages](#languages)). Tap the art to zoom.
- Only public information: the opponent's hidden cards are never revealed.

**Upper screen during a duel**
- *Duo field* (on by default): the game draws the duel field itself in true 16:9 (patched drawing code, no stretching, no black bars). Cut-ins, menus and results stay full screen as in the original. Can be switched off at any time.
- *Duel speed* 1×, 2× or 4×: the game computes several game frames per displayed frame during duels. Optional 60 FPS at 2× and 4×. Music and sound keep their speed and pitch. Holding a button runs the duel at normal speed.

**Lower screen outside duels**
- Main menu with the version, a ready indicator, the deck recipes card and the settings tiles.
- *GX design (0.6.0, not yet tested on the device)*: chamfered metal frames, dark blue gradients and gold highlights; in the main menu Jaden Yuki from the title screen of your own disc behind the card stack. Like the card backs, the image is read from your disc at runtime and is not part of the APK or this repository.
- *Deck recipes*: the game's 462 recipes of 125 characters and the player, grouped by character or by type, attribute, strategy or card series, plus your own decks from the loaded save and favourites. Search (on-screen keyboard), filters, grid or list view, main/extra/side deck, monster/spell/trap counts, owned and missing cards, and the boosters with a fixed card list that contain a missing card.
- Settings with tabs for display, duel (the game's own options such as auto draw, animations, message speed) and game aids.

**Game aids** (change the loaded save in memory; they become permanent when you save in the game)
- DP multiplier ×1/2/3/5/10 and "DP to maximum".
- Friendship multiplier and "Friendship of all" up to the limit of the current story chapter.
- "Missing cards ×3": at least three copies of every collectible card.
- "Lift the ban list" (switching off restores the list from the disc).
- "All boosters on sale" and "Open booster packs instantly".

**Saves and frontends**
- Export and import of Tag Force 3 saves as ZIP files from the emulator's main menu.
- Start from [Cocoon](#start-from-cocoon) and other frontends; "Exit" in the pause menu returns to the frontend.

**Updates (new in 0.5.0, tested on the AYN Thor)**
- A built-in updater under Settings → System installs newer releases of this repository after checking them; see [Updates](#updates).

**Deck functions (since 0.3.2; lab-tested)**
- *Use deck*: makes a recipe your current deck after a confirmation (main, extra and side deck). The old deck is saved to a free recipe slot first and can be loaded back in the game. Only in the game's main menu or on the story field, never during a duel, in the deck editor, in the shop or while the game saves.
- *Missing cards*: needed, owned and missing copies per card, a "Missing" tab, and adding exactly the missing copies of one card or of a whole deck.

**Languages (new in 0.4.0, tested on the AYN Thor)**
- Cards, deck recipes and all texts of the lower screen in English, German, French, Italian or Spanish, following the game's own language automatically or set by hand (see [Languages](#languages)).

## Languages

The European disc holds five complete card archives. TagForce-Duo reads the one of the shown language from your disc; the HD artwork is the same for all of them.

| Language | Card archive | Cards | Card terms | Interface |
|---|---|---|---|---|
| English | `cardinfo_eng.ehp` | 3,553 | TCG terms | yes |
| Deutsch | `cardinfo_ger.ehp` | 3,553 | TCG terms | yes |
| Français | `cardinfo_fra.ehp` | 3,553 | the game's own terms | yes (0.4.0) |
| Italiano | `cardinfo_ita.ehp` | 3,553 | the game's own terms | yes (0.4.0) |
| Español | `cardinfo_spa.ehp` | 3,553 | the game's own terms | yes (0.4.0) |

- **Auto** (default): the lower screen follows the language Tag Force 3 runs in. The game chooses it itself: on its language screen at the first start, under *Language Settings* in its main menu, or from the loaded save. The Android and emulator languages do not matter.
- **Manual**: Settings → Display → Language: Deutsch, English, Español, Français or Italiano. The choice is kept across restarts; *Reset settings* returns to Auto.
- Other languages fall back to English, and so does a damaged or changed card archive. Only the card archive of the shown language is kept in memory.
- The PSP save dialogs follow the emulator's system language, the save transfer dialogs the Android language.
- 0.3.x and earlier show German or English only, following the emulator language.

## Installation

1. Download `TagForce-Duo-<version>-arm64.apk` and `TagForce-Duo-<version>-arm64.apk.sha256` from the [Releases](https://github.com/shen61x/PPSSPP-Duo-TagForce/releases) page.
2. Check the file: `sha256sum -c TagForce-Duo-<version>-arm64.apk.sha256` (or compare the SHA-256 shown in the release notes).
3. Install the APK on the device (allow installing apps from this source when Android asks). Updates install over the previous version because every release is signed with the same key.
4. Start TagForce-Duo, open your Tag Force 3 image with the PPSSPP file browser and start the game. The companion appears on the second screen.
5. Saves live in the app's own storage. To move an existing save in, use **Tag Force 3 saves → Import** in the emulator's main menu; export your saves the same way before uninstalling.

**Obtainium:** add `https://github.com/shen61x/PPSSPP-Duo-TagForce`, set the APK filter to `TagForce-Duo-.*-arm64\.apk$` and leave pre-releases off. Releases use tags `tagforce-vX.Y.Z`. (Not yet tested with Obtainium.)

Try the game aids and the deck functions with a copy of your save first, and export your saves before using them.

## Updates

From 0.5.0 on, Settings → System → **Updates** finds and installs new versions:

- **Check** reads this repository's latest stable GitHub release (tag `tagforce-vX.Y.Z`). **Changes** shows its release notes, **Download** shows the progress in percent and can be cancelled, **Install** appears only after the download passed every check. **Not now** hides a version from the main menu.
- Checks before an installation is offered: HTTPS from GitHub only, the SHA-256 checksum file and GitHub's digest, size, package name, **the same signing certificate as the installed app**, a higher version and versionCode, the release's version number, your Android version and arm64. Android's own installer then asks you; there is no silent installation and no root.
- Not during a duel or while the game saves. Save in the game first: the emulator closes before Android's installation dialog, then start the app again. Saves, settings, decks and favourites stay.
- **Check for updates automatically** is off by default. When on, the app checks at most once a day at start, never during a duel, and only shows a quiet notice after the version in the main menu; it never downloads or installs by itself.
- No GitHub account or token, no other servers; only the update requests are sent. Without internet everything else works as before.
- Permissions added in 0.5.0, used only by the updater: Internet and "Install unknown apps" (Android asks you once). PPSSPP's own version check stays off.

## Start from Cocoon

Cocoon 3.12 and newer supports custom players. Create a player for the PlayStation Portable with the app `org.tagforceduo.android/org.ppsspp.ppsspp.PpssppActivity`, game passing `uri`, type `application/octet-stream`, or import the ready-made platform file [`tagforce/cocoon/psp-tagforce-duo.yaml`](https://github.com/shen61x/PPSSPP-Duo-TagForce/blob/main/tagforce/cocoon/psp-tagforce-duo.yaml). Then select that player for Tag Force 3 only. Step-by-step guide (German): [`tagforce/cocoon/ANLEITUNG.md`](https://github.com/shen61x/PPSSPP-Duo-TagForce/blob/main/tagforce/cocoon/ANLEITUNG.md). Other frontends can start the same activity with `ACTION_VIEW` and a `content://` URI.

## Building

The Fedora build uses Android SDK 37, NDK 29.0.14206865, CMake 3.31.6 and Temurin JDK 17.0.21.1+2. The manual GitHub workflow builds unsigned APKs from a selected source commit. The maintainer verifies the artifact and signs release APKs locally on Fedora. See [tagforce/BUILDING.md](https://github.com/shen61x/PPSSPP-Duo-TagForce/blob/main/tagforce/BUILDING.md) for both builds and for signing with your own key. [Automated tests](https://github.com/shen61x/PPSSPP-Duo-TagForce/blob/main/.github/workflows/tagforce-tests.yml) run on pushes to `main`.

## Known limitations

- Only Tag Force 3 EU `ULES01183` 1.02. Only tested on the AYN Thor.
- 60 FPS is available at 2× and 4× only; at 1× the game's frame counters would all need changes.
- Duel speed stays at 1× while WLAN is enabled (network duels).
- The deck search keyboard keeps its QWERTZ layout (the search ignores accents).
- Game aids and deck functions change the save in memory; nothing is permanent until you save in the game. Use a copy of your save first.
- "Unlock all partners" is not available (no independent unlock condition found), and 22 of the 48 booster packs stay "sold out" until the matching story chapter (the shop's own code decides).
- No automatic save backups; use export and import.
- Actions artifacts contain unsigned APKs for local verification and signing.
- Updater (0.5.0): after the installation, start the app again yourself. On Android 8.x the app may not be able to read an update's signature and then offers no installation; install the APK by hand. Versions before 0.5.0 have no updater.

## License

TagForce-Duo is free software under the **GNU General Public License, version 2 or (at your option) any later version**, like PPSSPP and PPSSPP-Duo. The full license text and the notices of bundled components are in [LICENSE.TXT](https://github.com/shen61x/PPSSPP-Duo-TagForce/blob/main/LICENSE.TXT); the original copyright notices in all files are kept. Each release names the exact source commit and tag it was built from. Details: [tagforce/LICENSES.md](https://github.com/shen61x/PPSSPP-Duo-TagForce/blob/main/tagforce/LICENSES.md).

## Acknowledgements

- [PPSSPP](https://github.com/hrydgard/ppsspp) by Henrik Rydgård and contributors: the emulator.
- [PPSSPP-Duo](https://github.com/mkaflowski/PPSSPP-Duo) by Mateusz Kafłowski and contributors: the dual-screen mod framework this fork builds on.
- [ygotfToolkit format notes](https://github.com/eireetm/ygotfToolkit) by eireetm: public descriptions of Tag Force file formats that helped the analysis (no code was taken).
- Developed with the help of Claude (Anthropic); commits made with it say so.
