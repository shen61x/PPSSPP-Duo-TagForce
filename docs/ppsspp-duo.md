# PPSSPP Duo (dual-screen Android build)

`duo` flavor of the Android port (`org.ppsspp.ppssppduo`, arm64 only) for dual-screen handhelds
such as the AYN Thor (main panel 1920x1080, second panel "Screen-2" 1240x1080 with its own touch).

Build: `gradlew :android:assembleDuoOptimized` (JDK 17+ to start Gradle) for playing. The
`duoDebug` variant builds the native code without optimizations: fine for light games, but heavy
ones run at about half speed (GTA LCS: 56% vs 100% in the same scene on the AYN Thor). Version: `duoVersionName` /
`duoVersionCode` in `android/build.gradle.kts`.

## Architecture

```
PpssppActivity ── DuoManager ── DuoPresentation (android.app.Presentation on the 2nd display)
                     │              ├─ tab bar (one tab per mod) + settings page
                     │              └─ active DuoMod (Android views)
                     └─ DuoDisplayPicker
DuoNative (JNI) ── android/jni/DuoBridge.cpp ── DuoBridge_OnFrame() on the emu thread
```

- The game keeps its single surface; the second screen is plain Android views, so it never slows
  the emulator down and keeps working while emulation is paused, in menus or loading.
- `DuoManager`: shown between `onStart` and `onStop` (survives `onPause`). Follows display hotplug
  and panel on/off with a debounced refresh. Displays are ranked by flags (user choice,
  `FLAG_PRESENTATION`, `FLAG_SECURE`), no device names.
- Swap screens (`DuoSettings.getGameOnSecondDisplay()`, off by default): for devices whose display 0
  is the bottom panel (Anbernic RG DS). `DuoManager.moveGameIfNeeded()` relaunches the
  `singleInstance` activity on the best other display with `ActivityOptions.setLaunchDisplayId()`
  (API 26+); the system reparents the task and recreates the activity there (the display change is
  not in `configChanges`), which keeps the emulator running like a rotation does. The Presentation
  then lands on display 0. The relaunch intent carries `EXTRA_MOVE_DISPLAY`, which `onNewIntent`
  ignores. Turning the setting or the second screen off moves the game back to display 0. A move the
  system ignores isn't retried until the setting changes or a display comes or goes.
- `DuoPresentation`: `FLAG_NOT_FOCUSABLE` so touching the second screen doesn't take input focus
  from the game (verified on the Thor: focus stays on display 0). Every mod callback is wrapped, a
  failing mod is logged and replaced by an error view.
- `DuoBridge.cpp`: input from mods is queued and applied on the emu thread after `NativeFrame()`
  (through `ControlMapper::PSPKey`, so the pause menu etc. gate it like touch controls). Presses
  older than 0.5 s are dropped; releases never are. Status, button presses and memory watches are
  copied between frames, so the UI thread never reads live emulator state.
- Master switch: `g_Config.bDualScreen` (Settings > System > "Use second screen"). Mod choices
  live in SharedPreferences (`DuoSettings`): default mod, remembered mod per game, haptics,
  immersive mode, display, swap screens.
- Immersive mode (on by default): a mod made for the running game (priority above 0) gets the
  whole screen, the tab bar is hidden. The generic mods and the settings keep their tabs. A swipe
  in from the middle of the left or right edge shows the tabs for 4 s or hides them again; the
  first time, an overlay explains it. The mod sees the touch until the swipe is recognized, then
  gets `ACTION_CANCEL`.
- The second screen has its own system back gesture, which takes edge swipes before the window
  sees them and sends the back to whatever has focus (never the Presentation, which can't take
  focus). While the tabs are hidden or the settings are open (the swipe closes them), the middle 200dp of both side edges (the most Android
  allows) is excluded from it with `setSystemGestureExclusionRects`; swipes elsewhere still go to
  the system.

## Writing a mod

The whole process (finding the data in RAM and the art on the disc, testing on a device or in
headless, the traps met so far) is in the
[ppsspp-duo-mod skill](../.claude/skills/ppsspp-duo-mod/SKILL.md), which Claude Code and OpenCode
load by themselves; the steps below are the minimum.

1. Subclass `org.ppsspp.ppsspp.duo.DuoMod` (generic mods in `duo/mods`, game-specific in `duo/games`).
2. Register it in `DuoModRegistry.createAll()`.

```java
public final class MyMod extends DuoMod {
	public String getId() { return "my_mod"; }          // stored in settings, never change it
	public String getTitle(Context c) { return "Mine"; }
	public int getPriority(DuoStatus s) {               // >0: auto-picked, <0: hidden
		return "UCES00995".equals(s.gameId) ? 100 : -1;
	}
	public View onCreateView(DuoModContext host) { ... }
	public void onStatus(DuoStatus s) { ... }           // every getStatusIntervalMs()
	public void onDestroyView() { ... }
}
```

`DuoModContext` gives a mod:

| Call | Notes |
|---|---|
| `pressButton(mask, down)` | `DuoNative.CTRL_*`. Hold for at least a frame, games poll once per frame. |
| `tapVirtKey(vk)` / `virtKey(vk, down)` | `DuoNative.VIRTKEY_*`: save/load state, fast forward, pause... |
| `setAnalog(stick, x, y)` | -1..1, positive y is up. |
| `pollButtonPresses()` | Presses from any source (physical pad too), with timestamps. |
| `setMemoryWatches(addr[], size[])` / `readMemoryWatch(i)` | Up to 16 ranges of 16 KB, copied every frame. Cleared when the mod is deactivated. |
| `findMemory(start, end, offsets[], values[], cb)` | Signature scan (u32 values at given offsets), one per frame. Use it instead of fixed addresses so other releases work. |
| `readGameFile(path, offset, size, cb)` | Up to 1 MB from `disc0:/...`, one request per frame, on the emu thread. |
| `setModuleWatches(modules[], offsets[], sizes[][, indexOffsets[], indexScales[]])` / `readMemoryWatches(epoch, first, count)` | Watches relative to a loaded module, optionally shifted by `scale * u32[module + indexOffset]` (a slot index the game keeps). Null while a module is missing or after a reset/state load (new epoch). |
| `setDisplayCrop(rect)` / `setDisplayCropRule(flag, mask, value, rect, nearAge, farAge)` | Main screen shows only part of the 480x272 picture, unstretched (final blit only, all backends). The rule variant is decided on the emu thread every frame from a module flag word, with a window of sample ages for games that show a scene some frames after they set the flag; reset on state load, reset and when the second screen goes inactive. |
| `setCodePatches(set, module, pointers, offsets, originals, replacements, enabled[, guard, alternates])` / `codePatchState(set)` | Up to 4 patch sets the emu thread keeps in the wanted state every frame and right after a state load (`CoreLifecycle::STATE_LOADED`). A site is code at module + offset (written with JIT invalidation, compared through `Memory::Read_Instruction`) or data at `u32[module + pointer] + offset` (user RAM only). A set changes only as a whole and only while every site holds its original or its replacement word; equal words are guards. `enabled` false or a null module restores the originals. `guard` (module name or null): the set is patched only while that module is loaded too, e.g. main module code during one scene. `alternates` (pairs of site index and word, or null): further known words of a site, the replacements of the set's other variants, so a set can switch variants and accepts a save state made with another one. Never patch a `jal` of a module whose load address you do not check: its target is relocated when the module loads (the main module's words can be relocated exactly from its `.rel.text`). Code is invalidated from the word before each site, because a JIT block ends at its branch and does not cover the delay slot. |
| `readModuleMemory(address, size, epoch, cb)` / `patchModuleMemory(address, expected, replacement, epoch, cb)` | One-shot read (64 KB) and compare-and-set write, one per frame on the emu thread. A patch writes nothing unless the whole range still equals `expected` and the epoch is current, and nothing while a PSP utility dialog (savedata, message, keyboard) or the savedata IO thread runs (`__UtilityDialogActive`): it answers `MEMORY_UNAVAILABLE` then. Only for explicit user actions. |
| `getStatus()` / `getGameIcon()` | Game ID, title, FPS, speed, save slot, pause state. |
| `setTabBarVisible(false)` | Full-screen mods. A tap on the top edge or a swipe in from the middle of a side edge shows the tabs for 4 s. |
| `haptic(view)` | Respects the haptics setting. |

`DiagnosticsMod` is the reference for memory reads, `PataponMod` for game-specific mods.

## Built-in mods

- **Dashboard**: icon, title, FPS/speed, clock/battery, save/load state with slot picker, fast
  forward, alt. speed, rewind, pause menu, pause, screenshot, mute.
- **Gamepad**: all PSP buttons and the analog stick, multi-touch.
- **Drums** (Patapon 1: UCES00995 tested; Patapon 2: UCES01177 tested, with its own Party song,
  PATA PON DON CHAKA; other releases by ID or title): drum pads and a song book that follows
  your drumming, physical buttons included. The pads can show the game's own drum artwork, read
  from `DATA_CMN.BND` at runtime (see `PataponArt`) and cached as a PNG. Next step: a beat indicator from the game's rhythm
  timer (needs its address, from a savestate taken during a mission).
- **Map** (GTA: Liberty City Stories): the city map built at runtime from the game's 64 radar
  textures in `GTA3PSPHR.IMG` (read through `readGameFile`, cached as a PNG in the app's files),
  with the player's arrow and trail, the radar blips (mission targets, destinations, with edge
  arrows when off screen) and a heading-up mode. The player pointer and the blip array are found
  by signature scans and cached per game version (on ULES00151 v3.00: `0x08B35EF8` and
  `0x08E4AAA0`), so other releases should work as long as those structures look the same.
- **Lumines** (ULES00043 v1.01; other releases by title): big preview of the three next blocks,
  score, high score, squares deleted, time and how full the board is. The game objects are on its
  heap, so they're found with a signature scan every session (see `LuminesMod`).
- **Telemetry** (Gran Turismo, UCES01245 v2.00): speed, rpm against the car's red line, gear,
  throttle and brake, and the whole track with every car on it (from the race map the game keeps
  in memory). The game look uses the HUD's digits, the car's picture and the track's logo and
  photo, read from `GT.VOL` at runtime (`GtVolume`, `Txs3`, `GtArt`) and cached as PNGs; a button
  switches to a plain look. The cars, telemetry and map are found by signature scans every race
  (see `GranTurismoMod`).
- **Battle** (Jeanne d'Arc, UCUS98700 v1.00): portrait, HP, MP and level of the party and the
  enemies (defeated ones in grayscale, guests tagged), with the turn number, drawn like the game's
  status window. The busts, the lettering (digits, HP, MP, TURN, Lv, PLAYER, ENEMY, GUEST) and the
  name plate are the game's own, decoded at runtime from `DATA/FACE/AF*_00.GIM` (with
  `MFACE*.GIM` as the fallback) and `DATA/GUI/MENU04.GIM` / `MENU01.GIM` on the disc (see
  `GimImage`, `JeanneArt`). The battle state is in the
  main module's data, so it's read from fixed addresses (see `JeanneDArcMod`); other releases
  aren't supported. Columns with many units switch to one-line rows, then scroll.
- **Cards** (Metal Gear Ac!d, ULUS10006 v1.00): the hand with each card's type, cost and short
  text, the full text of the card under the cursor, Snake's life, deck, cost and turn. Tapping a
  card moves the game's cursor to it (left/right presses, only while the game waits for a card from
  the hand, and only as long as each press moves the cursor). The cards are drawn as the game does,
  with their illustrations from `resident.qar` in `stage/init/_zar`, read at runtime and cached
  (see `MgaArt`). The hand, Snake and the status panel are
  found by the code pointers they hold; card records and the battle phase are static, names and
  texts come from the string table in `stage/com/_zar` (see `MetalGearAcidMod`).
- **Race** (WipEout Pure, UCUS98612 v2.00): position, lap, speed, shield energy, race and lap times
  (lap times are worked out from the race time when the lap changes), and a map of the track drawn
  from the cells every ship has passed. The ships are a static array in the main module (8 x 0x1C0
  at `0x08B72024`); the player's is the one with 0 at +0x84, and its controller (+0x144) leads to
  the energy and, through the physics object, the speed. Drawn like the game's HUD with its own
  lettering, the `FNT` font 0xD7B3DDA5 in `FE.wad`, read at runtime and cached (see
  `WipeoutFont`: the WAD is a hash table of files; the font's palette grey levels are the alpha).
  Other releases aren't supported.
- **Analyze** (Persona 3 Portable, ULES01523 v1.01; ULUS10512 is recognized but untested): in
  battles, the party's HP and SP (max HP and SP come from the per-level table, they aren't stored)
  and each enemy's level, arcana, HP and affinities, drawn like the Analyze screen. All affinities
  are shown, including those the player hasn't discovered yet (the save that records them is
  encrypted on disc and wasn't looked for in RAM). A flag word at `0x08C3BDB8` says whether a
  battle is on and points to its participants; characters and the battle tables (from `UNIT.TBL`)
  are in the main module's data, the enemy group on the heap (see `Persona3Mod`). The element icons,
  the Wk / Str / Nul / Rpl / Dm labels and the HUD faces (with their outlines) are read from
  `umd0.cpk` at runtime (a CRI CPK with CRILAYLA compression; Atlus SPR0 / TMX0 textures, see
  `Persona3Art`) and cached as PNGs.
- **Party** (Persona, ULUS10432 v1.00): in battles, a card per party member and per enemy, laid out
  like Shin Megami Tensei IV's (name, HP and SP with bars, portrait, level; knocked out units in
  black and white on gray, a card shakes and flashes when its unit loses HP). In dungeons, the
  floor's map instead, with a strip of the party below. Everything is in the main module's data:
  - Battle units at `0x08D03DC8 + n * 0x118` (0-4 the party in HUD order, 5-12 the enemies; the
    HUD reads these): u32 HP, max HP, SP, max SP, u16 id at +0x3E (the character, 1 the hero to 9
    Reiji, or the demon), the name at +0x40 (big-endian u16, uppercase and digits ASCII + 0x9F,
    lowercase ASCII + 0xA0, 0x8140 a space, 0xFFFF at the end), u8 level at +0x6A. The last
    battle's enemies stay with 0 HP. The party at `0x08CC51F8 + n * 0x80`, same fields, is up to
    date on the field but behind in battles.
  - `0x08B967BC` is 8 on the field and on the result screen, 0 in a battle and 13 while talking to
    a demon; a battle is shown while it isn't 8 and an enemy is alive.
  - Dungeons: the facing as f32 degrees at `0x08CCD8CC` (0 north, -90 east); the dungeon object at
    `*0x08CCBD5C` has the column at +0x2A, the row at +0x2C, the dungeon (0x11 for `pack/dng/d11`)
    at +0x46 and the floor at +0x48. The cells walked through are 72-byte bitmaps (24 rows of 3
    bytes, most significant bit first) from `0x08CC689C`, block `u8[0x08A92AD4 + dungeon] +
    floor`, the formula in the game's marking code at `0x0884C3DC`; a cell is marked once it's left.
  - Walls and doors come from `dXYm.bin`: u32 section count and sizes, sections from the next
    16-byte boundary; each floor is a 0x4AC-byte section (0x28-byte header, then 24x24 u16 cell
    types), and section 1 holds 12-byte type records from +0x14 (type t at (t - 1) * 12) with the
    north, south, east and west wall pieces in bytes 4-7. A door type has 4 or 5 in the low half of
    byte 3 and its side in the high half of byte 2 (1 N, 2 W, 4 E, 8 S); its pieces belong to the
    door. Room types have no pieces (walls come from the empty cells around them), and the pieces
    of a room's entrance cell towards the room are a frame. Checked on Lost Forest 1F only.
  - Portraits from the disc: the party's HUD faces are GIMs 0-8 of `pack/ch_menu.bin` (u32 count,
    u32 sizes, files from the next 16-byte boundary), demon n is GIM 2n of `pack/DVLAN.BIN` (u32
    start/end pairs from +8), the Analyze sprite (see `Persona1Art`, `Tools/duo/formats/p1_pack.py`
    and `p1_dngmap.py`).
- **Duel** (Yu-Gi-Oh! GX Tag Force, ULES00600 v1.01): the card under the cursor drawn like the
  game's own (frame tinted by kind, attribute icon, level stars, text box with ATK/DEF), its name,
  type and full text, a silver ATK/DEF panel with gold digits, both players' Life Points, whose
  turn it is and the phase. The duel modules load at the same addresses in every duel, so the
  state is read from fixed addresses (`0x09E4D1A0` card info, `0x09E6418C` / `0x09E64190` LP,
  `0x09E641AC` turn side, `0x09E641B8` phase). Card names, texts and properties come from
  `duelsys/cardinfo_eng.ehp` (EHP archive), the artwork from `card/cardh_e.cip` (a 128x64 DXT1
  atlas per card, put back together into 78x78), the frame, icons, panels and digits from
  `duel/basic_be.ehp` (see `TagForceMod`). The turn number isn't found yet, and only the DP and
  MP1 phase values were seen.
- **Duell** (Yu-Gi-Oh! GX Tag Force 3, ULES01183 v1.02): follows the game's visible card info
  panel. Names, descriptions and terms in the game's language (English, German, French, Italian or
  Spanish: `duelsys/cardinfo_<eng|ger|fra|ita|spa>.ehp`, 3,553 cards each) and 512×512 card art
  (`card/cardj_a.cip`, shared by all languages) come from the mounted disc. The game's language is the
  save work area's +0xFE04 bits 0-2 (1 eng … 5 spa; BOOT.BIN builds every language file name from it),
  read from the profile watch; a manual choice overrides it (0.4.0). Only that language's archive is
  kept; a refused archive falls back to English.
  The mod registers two read-only watch ranges relative to the loaded `modduel_draw`
  module. One watch frame supplies card ID, player LP, turn side and phase. Boot and state
  loads advance the watch epoch so a stale result can be discarded. Other disc revisions
  never install those watches. Touch scrolls the text or opens the artwork on the lower screen.
  Current ATK/DEF: `modduel_draw + 0x95A28` ATK, +4 DEF, +8 the card's category, 0 while the panel
  card is not on the field (so 0/0 on the field is a real value). Settings (0.2.7) live only on the
  lower screen in four tabs; the game's own options (+0xFE04..+0xFE06: message speed bits 4-5 of the
  first byte, card animation bits 3-4, duel effects bit 5 and confirm activation bit 7 of the second,
  auto draw bit 0, manual placement bit 3 and Destiny Draw bit 4 of the third) are edited one by one
  outside duels. The card encyclopedia was removed in 0.2.7; the deck database (below) followed in 0.3.0.
  Optional game functions (all off by default) act on the save work area of the main module
  `modehsys`: `modehsys + 0x2A1794 + 4 * u32[modehsys + 0x2BD8C0]` (BOOT.BIN accessor at vaddr
  0x31DC4). Fields: +0x0C play time (1/30 s), +0xFD5C player name, +0xFDFC DP and +0xFE00 DP total
  (both clamped to 999,999,999 by the add function at 0x50BA0), +0xFE04..+0xFE06 options, +0x11BA8
  3,553 card records of 4 bytes in ascending card id order (`u16`: bits 8-14 copies, 0x02 new;
  `u16`: bits 0-1 allowed copies). The game's own Forbidden & Limited list is BOOT.BIN +0x74D0C
  (114 entries); the whole BOOT.BIN is fingerprinted before any write. More fields: +0xFE0C
  24-byte character records indexed by character id (2..141 are the 140 story characters; No. 001
  in the free duel list is id 2), friendship `u16` at +22, setter 0x53E08 clamps to 0..8000;
  rel_story caps additions per chapter (1000 × chapter, chapter byte at +0x1A270). +0x16604: 48
  booster records of 42 bytes, byte 0 = 0xAA after story start, bits 0-2 of byte 1 = 0 hidden,
  1 sold out, 2 on sale (rel_shop re-applies chapter rules on entry). `modshop + 0x2ADF0` is the
  shop state machine (8 = pack opening animation, 9 = result list; cross there is the game's own
  "open all packs"); rel_shop.prx is fingerprinted too.
  "Duo field" (0.2.4): the game itself draws a 16:9 duel. The duel module draws the field around a
  fixed field centre x = 314 (field viewport `sceGuViewport(2122, 2044, 960, 544)`, 3D to 2D
  projections with 2122 or 2048.0 + 74.0, layers, banners and cards at 314); 64 code sites of
  `modduel_draw` move it to x = 240, skip the card panel, the LP bar art and the LP numbers (code that
  only draws) and put the duellists' pictures in the corners; one data set moves the phase bar
  layout (EHF resource 0x20003, pointer at `modduel_draw + 0x91C18`, origin at +0x74). Table and
  check: TagForce-Duo `tools/tf3_wide.py`. The main screen then shows PSP rows 1..270 (exactly
  16:9) while the module is loaded. If the module holds other code the patches stay off and the
  0.2.3 crop takes over: PSP x 146-480, y 26-272 while `modduel_draw + 0xA99D0` bits 0-3 == 0111,
  window 4..6 frames (the picture follows this flag 6 frames later). Result banners (0.3.0): the
  banner function D+182f0 draws the active result layout (address in D+a6d98) moved by -74, and that
  layout's full-screen dimming quad (at EHF section header word 10 + 0x48, per banner and language)
  then ended at x 406; set 3 moves its right edge from 2047 to 2367 units. Data sites can name a
  section: bits 24..29 of the offset = 1 + index of the header word (`DuoPatch.h`). Current ATK/DEF of the panel
  card: `modduel_draw + 0x95A28`.
  "Duel speed" (0.2.6: 1x, 2x, 4x, default 1x; frame rate original or 60 fps at 2x and 4x): the
  game paces itself in BOOT.BIN `modehsys` (at 0x08804000) + 0x1ED10, once per game frame: GE sync,
  vblank wait (30 fps mode; the mode word +0x11E9B8 is 30 everywhere, its 60 branch is unused), swap,
  frame counter at +0x11E9B4. Logic, animations, AI pauses, phase changes and LP counting count these
  frames (some draw animations also take a constant 1/30 s step), so there is no 60 fps pace at 1x.
  The patch (set 2, 9 words +0x1ED40..+0x1ED64 without +0x1ED58, `tools/tf3_speed.py`, originals
  relocated from `.rel.text`, checked against 140 RAM dumps) branches past both waits unless
  `counter & (N-1) == 0` or a button is held (pad state +0x120918); the 60 fps variants instead wait
  one vblank per frame (2x) or per second frame (4x), so every computed frame is shown. From
  +0x1ED68 on, with both waits, their return addresses and both delay slots, the function is
  unchanged. 0.2.5 also replaced the delay slot of `jal` at +0x1ED38: PPSSPP's JIT blocks end at their
  branch, so invalidating only the delay slot word left the old block running on the Thor (2x and 4x
  had no effect, 3x ran unthrottled; the lab missed it because its save/load flush clears the whole
  JIT cache). The bridge now invalidates from the word before each code site (`DuoPatch.h`), which
  also covers three 16:9 sites in delay slots. Guard `modduel_mgr`; the variants are alternates of
  each other. Off while WLAN is enabled. Logcat: "Tag Force 3: duel speed …" on changes and "Tag
  Force 3: pace … game frames/s (mode …), emulator … vblanks/s … flips/s" every 5 s in a duel. The
  duel engine's random state is `modduel_eng + 0x24BDCC` (MSVC LCG at +0x1E90AC), seeded once per
  duel from +0x221590 by `modduel_mgr` with a time-based value.
  "Deck recipes" (0.3.0 as "deck database", lower screen only, outside duels; a main menu with the deck
  recipes card, the settings tabs and the duel speed replaces the card sheet between duels; its card
  stack shows the game's card back, database/cardalbum.ehp :: dmy_card00.gim, 64x64 GIM): BOOT.BIN (file offset = vaddr + 0x54) holds an
  EHP archive at 0xD3834 with `RCP000.ydc`..`RCP660.ydc` and `recipe_name_?.bin`. YDC: u32
  0xCCCCCC01, u32, then u16 count + u16 card ids for main, extra and side deck. The loader at 0x583DC
  only takes recipes 0..461 (0x582DC); the name has the same number. Owners: 126 rows (u32 character,
  first recipe, count, 0) at vaddr 0x111F28; character names via the route table at 0xA6510 (148
  bytes, u16 id = variant << 8 | character, +4 internal name, +64 index into `chr_name_?.bin`, EHP at
  0xFEA04); faces `field/faceicon/mini_bup_<internal name>.gim` (4 × 3 faces of 30 × 40 in a 128 × 128
  GIM, first neutral). Destiny cards per recipe at 0x1110B8 (u32 count, u32 list; the game copies them
  into a duellist's 96-byte Destiny list, BOOT 0x58528). Boosters: 47 rows
  of (u32 group table, u32, u32) at 0xA2650, a group is (u32 list, u32 count), the lists stored right
  before their table; names `pack_name_str_?.bin` (EHP at 0x10D5D4). Save: the 192-byte deck block is
  u32 main, side, extra counts and u16 main[60] at +12, side[15] at +132, extra[15] at +162; the
  current deck is the 364-byte record at +0x4A34 (name +0x4A40, block +0x4A80; accessor 0x52780),
  followed by the characters' current decks; 50 user recipes of 372 bytes from +0x20 (u32 used, name
  at +4, ScePspDateTime at +0x44, block at +0x54, Destiny list at +0x114; accessor 0x5200C). The
  recipes are parsed from the BOOT.BIN read that the fingerprint needs anyway (TagForce-Duo
  `tests/TagForce3DeckTest.java`). 0.3.2 writes, after a confirmation on the lower screen: missing cards
  (card records +0x11BA8, only the deck's cards up to the copies it needs), then user recipes and
  current deck in one 19,328-byte patch (a free recipe slot gets the old deck the way the game's
  "Rezept speichern" writes it; the current record gets name, deck block and Destiny list). Only while
  `modfield` (story field, PDA) or `modtitle` (main menu with a loaded save) is loaded, outside duels and
  never while a PSP utility dialog runs. Lab (libretro, copies of a test save): written, saved in the
  game, cold start, loaded: the bytes are back exactly; the free duel uses the deck; "Rezept laden"
  shows and restores the backup.
  TagForce-Duo builds use PPSSPP's original launcher icons (android/normal/res) and start a game passed by
  ACTION_VIEW with `--pause-menu-exit`, so leaving from the pause menu returns to the frontend (Cocoon
  custom player: `org.tagforceduo.android/org.ppsspp.ppsspp.PpssppActivity`, `game: uri`).
  APK updater (0.5.0, Settings → System, `TagForce3Updater`; rules and transport without Android in
  `TagForce3Update` / `TagForce3Download`): GitHub's `/repos/shen61x/PPSSPP-Duo-TagForce/releases/latest`
  over HTTPS (no token; redirects followed by hand, only to github.com and its asset hosts; 15 s / 20 s
  time-outs; 403/429 rate limits), stable releases with tag `tagforce-vX.Y.Z` only, assets
  `TagForce-Duo-X.Y.Z-arm64.apk` and `.sha256` under that tag's download path. The APK is streamed into
  the app's files folder (`tagforce-update/`) with its SHA-256 checked against the checksum file and
  GitHub's asset digest, then read with `PackageManager.getPackageArchiveInfo`: same package, same
  signing certificates as the installed app, higher versionCode, versionName of the release, minSdk,
  arm64 libraries. Installation through a `PackageInstaller` session (bytes hashed again while written,
  `USER_ACTION_REQUIRED`), Android asks the player; refused during duels and while a PSP utility dialog
  runs (status field `utilityDialog` = `__UtilityDialogActive()`); the emulator closes through
  `DuoModContext.exitApp()` (PPSSPP's own "finish") right after Android's dialog appears. Automatic check
  (off by default): once a day at start, outside duels; a found version shows after the main menu
  title. Permissions INTERNET and REQUEST_INSTALL_PACKAGES only; PPSSPP's own version check stays off.
  Updater test builds (`tagforceUpdaterTest`, package `org.tagforceduo.android.updatetest`) add
  `duo/updatetest/src/…/TagForce3UpdateTestFeed`, which answers the same addresses from local files.
- **Screen off**: black, tab bar hidden.
- **Diagnostics**: raw status, display info, memory dump.

## Notes from eden-duo

Kept: Presentation + `FLAG_NOT_FOCUSABLE`/`KEEP_SCREEN_ON`, union of presentation-category and all
displays, debounced hotplug, dismiss listener, latched input, installable per-game content.
Avoided: driving the second screen from the guest's frame present (it froze on pause/loading), a
second swapchain on the game's queue (needed a vendor frame-pacer workaround on the Thor), tearing
down GPU objects from the UI thread after a timeout, game-specific code in the renderer, display
picking by name, no user setting to turn it off, logging enabled by default.

Duo currently builds game mods into the app. Register game integrations in
`DuoModRegistry.createAll()`.
