// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** ULES01183 1.02. See TagForce-Duo's drive-local RAM verification notes. */
final class TagForce3Profile {
	static final String GAME_ID = "ULES01183";
	static final String DISC_VERSION = "1.02";
	private static final String GMODULE = "disc0:/PSP_GAME/USRDIR/gmodule/";
	static final String[] FINGERPRINT_FILES = {GMODULE + "rel_duel_draw.prx", GMODULE + "rel_duel_eng.prx",
		GMODULE + "rel_duel_mgr.prx", TagForce3Data.BOOT_PATH, GMODULE + "rel_shop.prx"};
	static final String[] FINGERPRINTS = {
		"34d0f167ea51fbae9b6aeabfc095495102203f6e8f621cf2853b7d4305e247f7",
		"6bf761ab050b854153e361310fc59945e97387b71bc3914725f574585ff6fb59",
		"b80d31c17ad8b9e432e74bc3ed39db2c85e63c81978cc3899c72f91483bcb8f1",
		// Whole BOOT.BIN (module modehsys): save accessor, DP functions and the forbidden list.
		"518a43c0fb0dca0931593f28ef518b76d9f682a025968ff891213c8d0f1e1a5e",
		// Whole rel_shop.prx (module modshop): state machine of the booster shop.
		"38943b1386a10bb140a80a803531d099d08dbf1c92591dc833f76512c89ac7a6",
	};
	static final int[] FINGERPRINT_LENGTHS = {800296, 2939436, 4096, 1288140, 181856};
	static final int COMMON_STAGES = FINGERPRINT_FILES.length + 2;
	/**
	 * Current ATK and DEF (s32 each) of the card in the info panel, as the panel's lower bar shows
	 * them. Lab: a level 1 warrior with two +200 spells read 300/300 printed and 700/500 here, while
	 * the card block above keeps the printed values. Hand, spell and hidden cards read 0/0 with category
	 * (+8) 0; a monster on the field has its category there (0x0F in the lab), so real 0/0 is shown.
	 */
	static final int CURRENT_STATS = 0x95A28, CURRENT_SIZE = 12;
	/**
	 * Layer flags of the duel screen. Lab, 92 dumps and 8 frame-by-frame transitions: bits 0-2 are set
	 * while the duel field is drawn, bit 3 while a full-screen scene covers it (character cutscenes,
	 * attack and summon scenes, the result): field 0x87 / 0xC7, scene 0x8F, help 0x00, card details
	 * 0x80 / 0xC0. The picture follows a change of these flags exactly 6 frames later.
	 */
	static final int FIELD_FLAGS = 0xA99D0;
	static final int FIELD_MASK = 0x0F;
	static final int FIELD_VALUE = 0x07;
	static final int SCENE_LAG = 6;
	/** Crop window in frames: one frame before the field appears until one frame after it is gone. */
	static final int CROP_NEAR_AGE = SCENE_LAG - 2, CROP_FAR_AGE = SCENE_LAG;
	/** Field part of the duel screen without the card panel (x < 146) and the LP and turn bar with its lower rim (y < 26). */
	static final int[] FIELD_CROP = {146, 26, 480, 272};
	/**
	 * 16:9 Duo field: code patches for modduel_draw (rel_duel_draw.prx, fingerprint above). The duel
	 * draws the field around a fixed field centre x = 314 next to the card panel; each site below uses
	 * that centre (field viewport, 3D to 2D projections, layers, banners, cards and effects centred on
	 * the field) and gets the screen centre x = 240 instead; the card panel, the LP and turn bar art and
	 * the LP numbers are not drawn (only code that draws and nothing else is skipped) and the
	 * duellists' pictures go to the corners. PHASE_* moves the phase bar, a full-screen layout the module
	 * loads into the heap, by its origin. Lab: tools/tf3_wide.py (table check against the PRX),
	 * tools/tf3_wide_lab.py (runs), ANALYSE.md "Echtes 16:9". Kept in place by the emulator every frame
	 * and right after a state load (DuoModContext.setCodePatches).
	 */
	static final String WIDE_MODULE = "modduel_draw";
	/** BANNER_*: the dimming quad of the result banners reaches the right edge again (see tools/tf3_wide.py). */
	static final int WIDE_SET = 0, PHASE_SET = 1, BANNER_SET = 3;
	// BEGIN tools/tf3_wide.py java
	static final int[] WIDE_OFFSETS = {
		0x101F0, 0x10554, 0x1510C, 0x15230, 0x165C0, 0x17520, 0x18030, 0x183A4,
		0x183C4, 0x18AC8, 0x18B0C, 0x18B40, 0x18B44, 0x18F10, 0x18F14, 0x18F28,
		0x199C4, 0x199C8, 0x1A8B0, 0x1A8B8, 0x1A8BC, 0x1AA40, 0x1AA48, 0x1AE64,
		0x221F0, 0x226F0, 0x22880, 0x24974, 0x2A48C, 0x2C5C4, 0x2CD8C, 0x2D2C8,
		0x2D848, 0x2DE48, 0x2E520, 0x2F104, 0x2F614, 0x2FB24, 0x30038, 0x3054C,
		0x30A5C, 0x30F6C, 0x31480, 0x31994, 0x31EA4, 0x338A4, 0x33DC8, 0x3408C,
		0x34148, 0x34F54, 0x35114, 0x3552C, 0x36B68, 0x37248, 0x380FC, 0x38470,
		0x39830, 0x59D20, 0x66850, 0x670D0, 0x68970, 0x6B9A0, 0x6C830, 0x6FAE4,
	};
	static final int[] WIDE_ORIGINALS = {
		0x2406084A, 0x2406084A, 0x2405084A, 0x2405084A, 0x2407084A, 0x2406084A, 0x2407084A, 0xC6010028,
		0xE7A10034, 0x24050001, 0x24050001, 0x00408021, 0x3C020004, 0x24050093, 0x2406001B, 0x2406001B,
		0x27BDFF90, 0xAFBF000C, 0x2411008A, 0x24100012, 0x24100012, 0x24050094, 0x2406004B, 0x50400004,
		0x2402013A, 0x24050104, 0x2402013A, 0x2402013A, 0x8E450010, 0x3C094294, 0x3C084294, 0x3C084294,
		0x3C094294, 0x3C084294, 0x3C084294, 0x3C084294, 0x3C084294, 0x3C084294, 0x3C084294, 0x3C084294,
		0x3C084294, 0x3C084294, 0x3C084294, 0x3C084294, 0x3C084294, 0x2405013A, 0x3C05439D, 0x3C03439D,
		0x24050104, 0x2405013A, 0x3C05439D, 0x24050104, 0x3C03439D, 0x2405013A, 0x3C064294, 0x2405084A,
		0x2405084A, 0x2402013A, 0x2403013A, 0x3C05439D, 0x2408084A, 0x2415013A, 0x2402013A, 0x2409084A,
	};
	static final int[] WIDE_REPLACEMENTS = {
		0x24060800, 0x24060800, 0x24050800, 0x24050800, 0x24070800, 0x24060800, 0x24070800, 0x3C08C294,
		0xAFA80034, 0x2405FF9C, 0x2405FF9C, 0x100000C4, 0x00408021, 0x24050002, 0x24060002, 0x24060002,
		0x03E00008, 0x00801021, 0x2411FFF9, 0x2410FFF9, 0x2410FFF9, 0x24050003, 0x24060032, 0x10000004,
		0x240200F0, 0x240500BA, 0x240200F0, 0x240200F0, 0x240500F0, 0x3C090000, 0x3C080000, 0x3C080000,
		0x3C090000, 0x3C080000, 0x3C080000, 0x3C080000, 0x3C080000, 0x3C080000, 0x3C080000, 0x3C080000,
		0x3C080000, 0x3C080000, 0x3C080000, 0x3C080000, 0x3C080000, 0x240500F0, 0x3C054370, 0x3C034370,
		0x240500BA, 0x240500F0, 0x3C054370, 0x240500BA, 0x3C034370, 0x240500F0, 0x3C060000, 0x24050800,
		0x24050800, 0x240200F0, 0x240300F0, 0x3C054370, 0x24080800, 0x241500F0, 0x240200F0, 0x24090800,
	};
	static final int[] PHASE_POINTERS = {
		0x91C18, 0x91C18, 0x91C18, 0x91C18, 0x91C18,
	};
	static final int[] PHASE_OFFSETS = {
		0x00000000, 0x00000018, 0x00000038, 0x00000070, 0x00000074,
	};
	static final int[] PHASE_ORIGINALS = {
		0x1A464845, 0x00000060, 0x00000000, 0x011001E0, 0x00000000,
	};
	static final int[] PHASE_REPLACEMENTS = {
		0x1A464845, 0x00000060, 0x00000000, 0x011001E0, 0x0000FFB6,
	};
	static final int[] BANNER_POINTERS = {
		0xA6D98, 0xA6D98, 0xA6D98, 0xA6D98, 0xA6D98, 0xA6D98, 0xA6D98,
	};
	static final int[] BANNER_OFFSETS = {
		0x00000000, 0x0B000048, 0x0B00004C, 0x0B000050, 0x0B000054, 0x0B000058, 0x0B00005C,
	};
	static final int[] BANNER_ORIGINALS = {
		0x1A464845, 0x04880000, 0x07FF4000, 0x40000488, 0x00000000, 0x07FF4000, 0x40000000,
	};
	static final int[] BANNER_REPLACEMENTS = {
		0x1A464845, 0x04880000, 0x093F4000, 0x40000488, 0x00000000, 0x093F4000, 0x40000000,
	};
	// END tools/tf3_wide.py java
	/** With the patches the PSP picture itself is the 16:9 field: rows 1..270 of 272 are exactly 16:9. */
	static final int[] WIDE_CROP = {0, 1, 480, 271};
	/**
	 * Duel speed 2x and 4x, each at the original 30 fps or at 60 fps. The game paces itself in one
	 * function of its main module (BOOT.BIN, `modehsys`, fixed at 0x08804000): BOOT+0x1ED10 runs once
	 * per game frame, waits for vblank (30 fps: until two vblanks have passed), swaps the picture and
	 * counts the frame. Logic, animations, AI pauses, phase changes and LP counting all count these
	 * frames, so the game has no 60 fps pace at the original speed. 9 words before the first wait are
	 * replaced: at 30 fps a frame branches past both waits unless the counter is a multiple of N; at 60
	 * fps every frame (2x) or every second frame (4x) waits for one vblank (the game's own, otherwise
	 * unused 60 fps branch), so each computed frame is shown. A held button (the game's pad state,
	 * BOOT+0x120918) brings back the original pace. Both waits, their return addresses and both delay
	 * slots stay original (a delay slot belongs to the JIT block of its branch; 0.2.5 wrote one and the
	 * Thor's JIT kept running the old word). The emulator does not write while a thread runs the
	 * replaced words. Originals: BOOT.BIN relocated to 0x08804000 (tools/tf3_speed.py, checked against
	 * RAM dumps). Only while the duel manager is loaded (guard); all variants are alternates of each
	 * other. Lab: tools/tf3_speed_lab.py, ANALYSE.md "Duellgeschwindigkeit" and "60 FPS".
	 */
	static final String SPEED_MODULE = "modehsys", SPEED_GUARD = "modduel_mgr";
	static final int PACE_STATE = 0x11E9A8, PACE_SIZE = 0x18, PACE_COUNTER = 12, PACE_MODE = 16;
	static final int SPEED_SET = 2;
	// BEGIN tools/tf3_speed.py java
	static final int[] SPEED_OFFSETS = {
		0x1ED40, 0x1ED44, 0x1ED48, 0x1ED4C, 0x1ED50, 0x1ED54, 0x1ED5C, 0x1ED60,
		0x1ED64,
	};
	static final int[] SPEED_ORIGINALS = {
		0x3C020892, 0x8C4329B8, 0x2402001E, 0x1462000F, 0x00000000, 0x0E21C9E1, 0x3C030892, 0x8C6329BC,
		0x00431023,
	};
	static final int[][] SPEED_REPLACEMENTS = {
		{
			0x8E11000C, 0x8E021F70, 0x32310001, 0x0002880B, 0x16200010, 0x8E110014, 0x0E21C9E1, 0x00000000,
			0x00511023,
		},
		{
			0x8E11000C, 0x8E021F70, 0x32310003, 0x0002880B, 0x16200010, 0x8E110014, 0x0E21C9E1, 0x00000000,
			0x00511023,
		},
	};
	/** 60 fps at speed 2 and 4 (every game frame shown, n/2 frames per vblank). */
	static final int[][] FPS60_REPLACEMENTS = {
		{
			0x8E11000C, 0x8E021F70, 0x32310000, 0x0002880B, 0x16200010, 0x8E110014, 0x14400005, 0x00000000,
			0x10000009,
		},
		{
			0x8E11000C, 0x8E021F70, 0x32310001, 0x0002880B, 0x16200010, 0x8E110014, 0x14400005, 0x00000000,
			0x10000009,
		},
	};
	// END tools/tf3_speed.py java
	static final int[] SPEED_POINTERS = new int[SPEED_OFFSETS.length];
	static {
		java.util.Arrays.fill(SPEED_POINTERS, -1);
	}

	/** A stored speed mapped to an offered one (a 3x setting from 0.2.5 becomes 2x). */
	static int validSpeed(int speed) {
		return speed >= 4 ? 4 : speed >= 2 ? 2 : 1;
	}

	/** The next speed for the tempo button: 1x, 2x, 4x, 1x... */
	static int nextSpeed(int speed) {
		int s = validSpeed(speed);
		return s == 1 ? 2 : s == 2 ? 4 : 1;
	}

	/** Speeds that can show every game frame at 60 fps (speed / 2 frames per vblank): all faster ones. */
	static boolean fps60Supported(int speed) {
		return speed == 2 || speed == 4;
	}

	/** The words of speed 2 or 4, at 60 fps if asked for. */
	static int[] speedReplacements(int speed, boolean fps60) {
		int row = validSpeed(speed) == 4 ? 1 : 0;
		return fps60 ? FPS60_REPLACEMENTS[row] : SPEED_REPLACEMENTS[row];
	}

	/** Pairs of site index and word for every variant, so the emulator can switch between them. */
	static int[] speedAlternates() {
		int[] pairs = new int[2 * SPEED_OFFSETS.length * (SPEED_REPLACEMENTS.length + FPS60_REPLACEMENTS.length)];
		int n = 0;
		for (int[][] table : new int[][][] {SPEED_REPLACEMENTS, FPS60_REPLACEMENTS}) {
			for (int[] words : table) {
				for (int i = 0; i < words.length; i++) {
					pairs[n++] = i;
					pairs[n++] = words[i];
				}
			}
		}
		return pairs;
	}
	static final String M = TagForce3Save.MODULE;
	static final String[] MODULES = {"modduel_draw", "modduel_draw", "modduel_eng", M, M, M, M, TagForce3Save.SHOP_MODULE, "modduel_draw", "modduel_draw", SPEED_MODULE,
		TagForce3Decks.FIELD_MODULE, TagForce3Decks.TITLE_MODULE};
	static final int[] OFFSETS = {0x959A0, 0xA6E34, 0x24BDE0, TagForce3Save.BASE, TagForce3Save.BASE + TagForce3Save.PROFILE,
		TagForce3Save.BASE + TagForce3Save.FRIENDS, TagForce3Save.BASE + TagForce3Save.CHAPTER, TagForce3Save.SHOP_STATE, CURRENT_STATS, FIELD_FLAGS, PACE_STATE, 0, 0};
	static final int[] SIZES = {0x28, 0x3C, 4, TagForce3Save.HEADER_SIZE, TagForce3Save.PROFILE_SIZE,
		TagForce3Save.FRIEND_BYTES, TagForce3Save.CHAPTER_SIZE, 4, CURRENT_SIZE, 4, PACE_SIZE, 4, 4};
	static final int I = TagForce3Save.INDEX, S = TagForce3Save.INDEX_SCALE;
	static final int[] INDEX_OFFSETS = {-1, -1, -1, I, I, I, I, -1, -1, -1, -1, -1, -1};
	static final int[] INDEX_SCALES = {0, 0, 0, S, S, S, S, 0, 0, 0, 0, 0, 0};
	static final int DUEL_WATCHES = 3;
	static final int SAVE_WATCHES = 2;
	static final int FRIEND_WATCH = 5;
	static final int CHAPTER_WATCH = 6;
	static final int SHOP_WATCH = 7;
	static final int CURRENT_WATCH = 8;
	static final int FIELD_WATCH = 9;
	/** Diagnostics: the BOOT pacing block (+12 frame counter, +16 mode 30/60), see SPEED_*. */
	static final int PACE_WATCH = 10;
	/** Places where deck takeovers are proven in the lab: a watch reads only while its module is loaded. */
	static final int PLACE_WATCHES = 11, PLACE_COUNT = 2;

	/** The rule the emulator applies per frame: the field is drawn and no full-screen scene covers it. */
	static boolean fieldShown(byte[] watch) {
		return watch != null && watch.length == 4 && (watch[0] & FIELD_MASK) == FIELD_VALUE;
	}

	/** A field relative to a loaded module, optionally shifted by a u32 slot index in that module. */
	record ModuleField(String module, int offset, int indexOffset, int indexScale) {}
	private static final int CUTSCENE_PHASE = 7;

	private TagForce3Profile() {}

	static void checkHash(byte[] bytes, String hash) {
		try {
			byte[] actual = MessageDigest.getInstance("SHA-256").digest(bytes);
			for (int i = 0; i < actual.length; i++) {
				int expected = Integer.parseInt(hash.substring(i * 2, i * 2 + 2), 16);
				if ((actual[i] & 255) != expected) throw new IllegalArgumentException("Abweichende TF3-Disc-Datei");
			}
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	static final class Duel {
		final int cardId, ownLp, opponentLp, phase, side, turn;
		final boolean cutscene;

		Duel(int cardId, int ownLp, int opponentLp, int phase, int side, int turn, boolean cutscene) {
			this.cardId = cardId;
			this.ownLp = ownLp;
			this.opponentLp = opponentLp;
			this.phase = phase;
			this.side = side;
			this.turn = turn;
			this.cutscene = cutscene;
		}

		boolean finished() { return ownLp == 0 || opponentLp == 0; }
	}

	/** Owned by one RAM epoch. A cutscene cannot publish a new or hidden card. */
	static final class Tracker {
		private Duel last;

		Duel observe(byte[] frame) {
			Duel current = decode(frame);
			if (current == null || !current.cutscene) {
				last = current;
				return current;
			}
			if (last == null || last.finished() || (current.turn > 0 && current.turn < last.turn)) {
				last = null;
				return null;
			}
			int visible = current.cardId == last.cardId ? current.cardId : 0;
			last = new Duel(visible, current.ownLp, current.opponentLp, last.phase, current.side, current.turn, true);
			return last;
		}
	}

	/** {ATK, DEF} of the panel card in the duel, or null if the panel has none (0/0) or the values are implausible. */
	/**
	 * Current ATK/DEF of the panel card while it is on the field. The draw module keeps a field block
	 * at CURRENT_STATS: ATK, DEF, then the card's category, which is 0 while the panel shows a card that
	 * is not on the field (hand, spells, traps; lab trace 1 Dec 2026). So 0/0 on the field is a real
	 * value, and null means "show the printed values".
	 */
	static int[] currentStats(byte[] watch) {
		if (watch == null || watch.length != CURRENT_SIZE) return null;
		ByteBuffer data = ByteBuffer.wrap(watch).order(ByteOrder.LITTLE_ENDIAN);
		int atk = data.getInt(0), def = data.getInt(4), category = data.getInt(8);
		if (category == 0 || atk < 0 || def < 0 || atk > 99999 || def > 99999) return null;
		return new int[] {atk, def};
	}

	static Duel decode(byte[] frame) {
		if (frame == null || frame.length != SIZES[0] + SIZES[1] + SIZES[2]) return null;
		ByteBuffer data = ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN);
		int state = SIZES[0];
		int ownLp = data.getInt(state + 0x0C);
		int opponentLp = data.getInt(state + 0x10);
		int side = data.getInt(state + 0x2C);
		int phase = data.getInt(state + 0x38);
		int turnIndex = data.getInt(state + SIZES[1]);
		if (ownLp < 0 || ownLp > 99999 || opponentLp < 0 || opponentLp > 99999
				|| (ownLp == 0 && opponentLp == 0)) return null;
		int cardId = ownLp == 0 || opponentLp == 0 ? 0 : data.getInt(0);
		if (cardId < 3720 || cardId > 7993) cardId = 0;
		int turn = turnIndex >= 0 && turnIndex < 65535 ? turnIndex + 1 : 0;
		return new Duel(cardId, ownLp, opponentLp, phase, side, turn, phase == CUTSCENE_PHASE);
	}
}
