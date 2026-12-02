# Changelog

All versions are based on PPSSPP-Duo `duo-v0.13.0` (`341cf6d6`). "Device" means tested by the maintainer on the AYN Thor; "lab" means tested with the libretro core and copies of a test save.

## 0.3.2 – unreleased (lab-tested, device test pending)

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
