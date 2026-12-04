# Changelog

All versions are based on PPSSPP-Duo `duo-v0.13.0` (`341cf6d6`). "Device" means tested by the maintainer on the AYN Thor; "lab" means tested with the libretro core and copies of a test save.

## 0.6.0 – automated (published before the device test)

Published at the maintainer's explicit request before the device test, so that it can be installed through the built-in updater. Not yet tested on the AYN Thor.

**Tested**
- Automated: all host tests of 0.5.0 (cards, game functions, saves, deck recipes, updater, Cocoon, crop, patches), interface texts in five languages, Android API type check with and without the new design, JNI names, reproducible source tree; the title-screen image is decoded by the app's own decoder from all five language archives of the disc.
- Device: not yet tested on the AYN Thor.

**Changed**
- **GX design for the lower screen** outside duels and in the settings: chamfered metal frames with a gold-to-cyan rim, dark blue gradients, gold highlights, a fan of faint light rays and a gold glow behind the card stack. Same menus, buttons, texts and controls as before; nothing was added or removed.
- **Main menu:** Jaden Yuki from the title screen of your own disc stands behind the deck recipes' card stack, softly faded into the panel; the card backs are your disc's original card backs as before. The image is read once per disc at runtime (`title_menu/title_menu_e.ehp`, 66,852 bytes), only in the main menu and never during a duel; without a readable disc the panel simply shows no portrait. Neither the image nor any other game graphic is part of the APK or this repository.
- The four area buttons of the deck recipes card shrink long names to fit (for example "Personnages").
- Version 0.6.0, versionCode 16.

**Unchanged**
- Game functions, game aids, deck functions, save handling, the updater, the upper screen and the duel view.

## 0.5.0 – device

**Tested**
- Device (AYN Thor): update 0.4.0 → 0.5.0 with saves and settings kept; check against GitHub and downgrade protection; separate test app with a local update source: update 0.5.0 → 0.5.1 found, download cancelled and repeated, APK verification, Android's install permission, emulator closed before the installation, 0.5.1 installed and restarted, downloaded APK and `update.properties` removed afterwards; existing design unchanged. Not yet checked on the device: the automatic check after 24 hours.
- Automated and lab: see the release notes.

**Added**
- **Built-in APK updater** under Settings → System, in the existing design: installed and newest available version, Check, Changes (the release notes), Download with progress in percent, Cancel, Install, Not now. Only the buttons that fit the current state are shown; Install appears only after a completely verified download.
- Source: only this repository's GitHub releases (`releases/latest`, stable releases with tag `tagforce-vX.Y.Z`, assets `TagForce-Duo-X.Y.Z-arm64.apk` and `.sha256`), over HTTPS, without a GitHub account or token, no other servers.
- Before an installation is offered: HTTPS and GitHub hosts only (redirects checked one by one), SHA-256 against the checksum file and GitHub's asset digest, exact size, package name, **the same signing certificate as the installed app**, higher versionCode, the release's version, Android version (minSdk) and arm64. Android's own installer asks for confirmation; no root, no silent installation.
- Not during a duel or while the game saves; a reminder to save first, then the emulator closes cleanly before Android's dialog. Saves, settings, decks and favourites stay (same package, same key, unchanged save format).
- **Check for updates automatically** (off by default, kept across restarts): at most once a day at start, never during a duel, no download or installation; a found update shows quietly after the version in the main menu, "Not now" hides that version.
- All new texts in English, German, French, Italian and Spanish.

**Security and resources**
- Permissions: `INTERNET` and `REQUEST_INSTALL_PACKAGES` only (other network, storage, camera, location permissions stay removed); PPSSPP's own version check stays off. Nothing is sent but the requests themselves.
- Downloads run in the background at low priority, streamed to the app's own storage (never held in memory), after a free-space check; partial, cancelled or rejected downloads are deleted at once, an installed update file at the next start.
- Without internet everything else works as before.

**Changed**
- Version 0.5.0, versionCode 15.

## 0.4.0 – device

Device test on the AYN Thor: all five languages, Auto mode and the kept language choice. Includes everything of 0.3.2.

**Tested**
- Device: all five languages, Auto mode, language choice kept after a restart.
- Automated: 17,765 card entries with identical IDs and values in all languages, HD artwork mapping, type-line terms against the game's own texts, damaged archives, 264 interface texts × 5 languages, save, deck recipe, patch and build tests, reproducible source tree `38f7db73`.
- Lab: the game's language screen and *Language Settings*, save state loading, Italian, French, Spanish and English duels compared with the game's own card display.

**Added**
- **Five European languages** for cards, deck recipes and the whole lower-screen interface: English, German, French, Italian and Spanish. Card name, text, monster type, card kind, attribute, level and printed and current ATK/DEF come from the matching card archive of your own disc (`cardinfo_eng/ger/fra/ita/spa.ehp`, 3,553 cards each); HD artwork is shared by all languages. No machine translation, no external card database.
- **Automatic language:** the lower screen follows the language the game itself runs in (chosen in the game's language screen or main menu, or brought by the loaded save), not the Android or emulator language. Read-only from the save work area; switches also during a duel and after loading a save state.
- **Language setting** under Display: Auto (default), Deutsch, English, Español, Français, Italiano, with a line showing the game's and the shown language. The choice is kept across restarts.
- French, Italian and Spanish texts for every screen of the app, using the game's own terms in each language (types, attributes, card kinds, recipe and ban-list names, option names); the emulator's "Tag Force 3 Saved Data" entry in French, Italian and Spanish.

**Safety and memory**
- Only the card archive of the shown language is read and kept in memory; switching drops the other language's catalog, search index and cached texts. A damaged or changed archive is refused (checksum) and English is shown instead; texts of two languages are never mixed.

**Changed**
- Deck search ignores accents in all languages (é = e, ñ = n, œ = oe); the "Series" grouping knows the generic first words of French, Italian and Spanish card names. German and English groups are unchanged.

## 0.3.2 – released (lab-tested)

**Added**
- Deck recipes: **Use deck** takes a recipe over as the current deck (main, extra and side deck, Destiny cards) after a confirmation on the lower screen showing name, deck sizes, owned and missing copies, ban list state and the backup slot.
- The previous deck is saved to the first free user recipe slot first, exactly as the game's own "Save recipe" does, and can be loaded back in the game ("Load recipe"). An existing identical backup is reused; with all 50 slots in use the button says "Use without backup".
- Stock per card (needed, owned, missing, across main, extra and side deck), a **Missing** tab, and **adding exactly the missing copies** of one card or of a whole deck. Other cards stay unchanged.
- Status line for successful and failed deck actions.
- Fedora build script: `--cleanup VERSION BACKUP_DIR [--preview]` removes old source trees, build records and APKs after the device test.

**Safety**
- Deck actions write only in the game's main menu or on the story field, never during a duel, in the deck editor, in the shop or in the pause menu; decks over the save's ban list are refused.
- Emulator: memory patches are refused while a PSP utility dialog or the savedata I/O thread runs (the game is saving or loading).

**Changed**
- The recipe card list formerly called "favourite cards" is the recipe's Destiny list.

## 0.3.1 – device

- New main menu design with the **Deck recipes** card (renamed from "deck database"), four settings tiles, duel speed line.
- Game aids page redesigned; removed "Friendship of one character" and "Missing cards ×1".
- Original PPSSPP launcher icon.
- Cocoon custom player configuration; games started by a frontend get "Exit" in the pause menu (`--pause-menu-exit`).
- Settings opened from the main menu close when a duel starts.
- Fedora build script: `--auto` finds SDK, JDK and the project key, checks patches, version and certificate (both `apksigner` output formats) and copies the APK to `~/Downloads`.

## 0.3.0 – lab, then device (one fix)

- Main menu outside duels and the deck database: 462 recipes, characters, archetypes, own decks, favourites, search, filters, owned and missing cards.
- Settings tab "Progress" renamed to "Game aids".
- Fixed: on the win screen with the 16:9 field the right edge of the dimmed area was missing.
- Fixed: Android build error in the deck parser (Java API level).

## 0.2.7 – lab

- New settings design (tabs Display, Duel, Progress, System); the game's own duel options one by one instead of a single "fast duels" switch; card lexicon removed.

## 0.2.6 – device

- 60 FPS at 2× and 4× duel speed; speeds are now 1×, 2× and 4×.
- Fixed: 2× and 4× had no effect on the device (a patched word in a branch delay slot kept running from the old JIT block).

## 0.2.5 – lab

- Duel speed: the game computes several game frames per displayed frame during duels; music unchanged.

## 0.2.4 – lab

- True 16:9 Duo field: 64 code sites of the duel module and the phase bar origin are patched, upper screen shows PSP lines 1–270 without bars.

## 0.2.3 – lab

- Pixel-exact crop of the field without re-centring.

## 0.2.2 – device

- Duo field: the upper screen shows the duel field without the game's card panel.

## 0.2.1 – lab

- Game aids: friendship, boosters on sale, open boosters instantly, DP multiplier.

## 0.2.0 – lab

- Duel view reworked, German and English following the emulator language, card lexicon (removed again in 0.2.7).
- First game aids: missing cards, DP, lift ban list.

## 0.1.1 – device

- First version: lower-screen duel companion with life points, turn, phase and the selected card with HD art and full text from the player's own disc; separate application id `org.tagforceduo.android`; export and import of Tag Force 3 saves as ZIP.
