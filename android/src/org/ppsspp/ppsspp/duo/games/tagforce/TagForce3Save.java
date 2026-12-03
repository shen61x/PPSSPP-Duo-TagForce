// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * The loaded save work area of ULES01183 1.02 in PSP RAM. Android-free, so every edit is host-tested.
 *
 * Evidence (see ANALYSE.md, "Phase 2 · Spielstand-Arbeitsbereich"): BOOT.BIN `modehsys` returns the
 * work area as module + 0x2A1794 + 4 * u32[module + 0x2BD8C0] (accessor at vaddr 0x31DC4). The DP
 * functions at 0x50B68 and 0x50BA0 read +0xFDFC and +0xFE00 and clamp to 999,999,999. Field layouts
 * were confirmed with separate test states in the ARM64 libretro lab, never with a real save.
 */
final class TagForce3Save {
	static final String MODULE = "modehsys";
	static final int BASE = 0x2A1794;
	static final int INDEX = 0x2BD8C0;
	static final int INDEX_SCALE = 4;
	/** Watch 1: header and play time. Watch 2: player name, DP, DP total and options. */
	static final int HEADER_SIZE = 0x10;
	static final int PROFILE = 0xFD5C;
	static final int PROFILE_SIZE = 0xAC;
	static final int HEADER_VALUE = 0x00030000;
	static final int PLAY_TIME = 0x0C;
	static final int DP = 0xFDFC;
	static final int DP_TOTAL = 0xFE00;
	static final int OPTIONS = 0xFE04;
	static final int OPTIONS_SIZE = 3;
	static final int CARDS = 0x11BA8;
	static final int CARD_COUNT = 3553;
	static final int CARD_BYTES = CARD_COUNT * 4;
	static final int MAX_DP = 999_999_999;
	/** Play time ticks are 1/30 s. A gain must happen while the clock runs continuously. */
	static final int MAX_TICKS_PER_OBSERVATION = 30 * 20;
	static final int MAX_DP_GAIN = 1_000_000;
	static final int MAX_COPIES = 99, DECK_COPIES = 3;

	/** Forbidden and limited list in BOOT.BIN: u16 card id, u16 status 0/1/2, 114 entries. */
	static final int BANLIST_OFFSET = 0x74D0C;
	static final int BANLIST_ENTRIES = 114;
	static final int BANLIST_SIZE = BANLIST_ENTRIES * 4;
	static final String BANLIST_HASH = "e45fef267416c58294003ea3c2f540b7636ed1afdf3a0991f63d01c1e14acaf9";

	private TagForce3Save() {}

	/**
	 * The game's own language, read from the option bytes (+0xFE04 bits 0-2) of the work area. BOOT.BIN
	 * builds every language-dependent file name from it (getter at vaddr 0x53B80, 34 callers, among them
	 * "cardinfo_" + the 3-letter code at 0x2E684), the boot language screen and "Language Settings" of the
	 * main menu set it, and a loaded save brings its own. Null while unknown (0 before boot).
	 */
	static TagForce3Data.Language language(View view) {
		return view == null ? null : TagForce3Data.Language.fromGame(view.options[0] & 7);
	}

	static TagForce3Profile.ModuleField field(int offset) { return new TagForce3Profile.ModuleField(MODULE, BASE + offset, INDEX, INDEX_SCALE); }

	/** Header and profile watch contents of one frame. */
	static final class View {
		final int playTime, dp, dpTotal;
		final byte[] options;
		final boolean loaded;

		View(byte[] header, byte[] profile) {
			if (header == null || profile == null || header.length != HEADER_SIZE || profile.length != PROFILE_SIZE) {
				throw new IllegalArgumentException("Spielstandausschnitt");
			}
			ByteBuffer h = le(header), p = le(profile);
			playTime = h.getInt(PLAY_TIME);
			dp = p.getInt(DP - PROFILE);
			dpTotal = p.getInt(DP_TOTAL - PROFILE);
			options = Arrays.copyOfRange(profile, OPTIONS - PROFILE, OPTIONS - PROFILE + OPTIONS_SIZE);
			boolean named = p.getShort(0) != 0;
			loaded = h.getInt(0) == HEADER_VALUE && named && playTime > 0
				&& dp >= 0 && dp <= MAX_DP && dpTotal >= 0 && dpTotal <= MAX_DP;
		}

		private View(View base, int dp) {
			playTime = base.playTime;
			this.dp = dp;
			dpTotal = base.dpTotal;
			options = base.options;
			loaded = base.loaded;
		}

		View withDp(int value) { return new View(this, value); }

		static View of(byte[] frame) {
			if (frame == null || frame.length != HEADER_SIZE + PROFILE_SIZE) return null;
			return new View(Arrays.copyOfRange(frame, 0, HEADER_SIZE), Arrays.copyOfRange(frame, HEADER_SIZE, frame.length));
		}
	}

	/** Detects a load or a reset of the work area between two observations of one RAM epoch. */
	static boolean continuous(View previous, View current) {
		if (previous == null || current == null || !previous.loaded || !current.loaded) return false;
		long ticks = (long)current.playTime - previous.playTime;
		return ticks >= 0 && ticks <= MAX_TICKS_PER_OBSERVATION;
	}

	/**
	 * Multiplies DP the game itself has just credited. The game's add function raises the balance and
	 * the lifetime total by the same amount; a save load, a purchase or our own write does not.
	 */
	static final class DpMultiplier {
		private View last;

		/** Returns the balance to write, or -1. */
		long observe(View current, int factor) {
			View previous = last;
			last = current;
			if (factor <= 1 || !continuous(previous, current)) return -1;
			long gain = (long)current.dp - previous.dp;
			if (gain <= 0 || gain > MAX_DP_GAIN || gain != (long)current.dpTotal - previous.dpTotal) return -1;
			long target = Math.min(MAX_DP, current.dp + gain * (factor - 1));
			return target > current.dp ? target : -1;
		}

		/** Our own successful write: the next observation starts from this balance. */
		void wrote(int dp) {
			if (last != null) last = last.withDp(dp);
		}

		void reset() { last = null; }
	}

	static byte[] dpBytes(int dp) { return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(dp).array(); }

	// Options (+0xFE04..+0xFE06), mapped with separate test states by flipping single bits and
	// reading the game's own options screen:
	// FE04: bits 0-2 game language (never written, see language()), bit 3 tutorial, bits 4-5 message speed 0-2.
	// FE05: bits 3-4 card animation 0-3, bit 5 duel effects, bit 7 confirm card activation.
	// FE06: bit 0 auto draw, bits 1-2 chain dialog, bit 3 manual placement, bit 4 Destiny Draw.
	// Values as the options screen shows them: message speed 0 slow, 1 normal, 2 fast; card animation
	// 0 slow .. 3 very fast; one-bit options 1 = on (manual placement 1 = manual).
	enum Option {
		MESSAGE_SPEED(0, 4, 3, 3), CARD_ANIMATION(1, 3, 3, 4), DUEL_EFFECTS(1, 5, 1, 2), CONFIRM_ACTIVATION(1, 7, 1, 2),
		AUTO_DRAW(2, 0, 1, 2), MANUAL_PLACEMENT(2, 3, 1, 2), DESTINY_DRAW(2, 4, 1, 2);

		final int index, shift, mask, values;

		Option(int index, int shift, int mask, int values) {
			this.index = index;
			this.shift = shift;
			this.mask = mask;
			this.values = values;
		}
	}

	static int option(byte[] options, Option option) {
		checkOptions(options);
		return ((options[option.index] & 0xFF) >> option.shift) & option.mask;
	}

	/** The option bytes with one option set. Every other bit (language, tutorial, chain dialog) stays. */
	static byte[] withOption(byte[] options, Option option, int value) {
		checkOptions(options);
		if (value < 0 || value >= option.values) throw new IllegalArgumentException("Optionswert");
		byte[] result = options.clone();
		int bits = option.mask << option.shift;
		result[option.index] = (byte)((result[option.index] & ~bits) | (value << option.shift));
		return result;
	}

	private static void checkOptions(byte[] options) {
		if (options == null || options.length != OPTIONS_SIZE) throw new IllegalArgumentException("Optionsbytes");
	}

	/** The game's own forbidden and limited list, card id to status 0, 1 or 2. */
	static Map<Integer, Integer> banlist(byte[] table, int[] ids) {
		if (table == null || table.length != BANLIST_SIZE) throw new IllegalArgumentException("Bannlistengröße");
		TagForce3Profile.checkHash(table, BANLIST_HASH);
		ByteBuffer data = le(table);
		Map<Integer, Integer> result = new HashMap<>();
		int previous = 0;
		for (int i = 0; i < BANLIST_ENTRIES; i++) {
			int id = data.getShort(i * 4) & 0xFFFF, status = data.getShort(i * 4 + 2) & 0xFFFF;
			if (status < previous || status > 2 || Arrays.binarySearch(ids, id) < 0 || result.put(id, status) != null) {
				throw new IllegalArgumentException("Bannlisteneintrag");
			}
			previous = status;
		}
		return result;
	}

	/** Index of a card record is the card's position in ascending card id order. */
	static int[] checkIds(int[] ids) {
		if (ids == null || ids.length != CARD_COUNT) throw new IllegalArgumentException("Kartenanzahl");
		for (int i = 1; i < ids.length; i++) if (ids[i] <= ids[i - 1]) throw new IllegalArgumentException("Kartenreihenfolge");
		return ids;
	}

	static int copies(byte[] records, int index) { return (records[index * 4 + 1] & 0x7F); }
	static int status(byte[] records, int index) { return records[index * 4 + 2] & 3; }

	/** Tokens and the coin are stored with status 0 but do not appear in the game's list. */
	static boolean collectible(byte[] records, int index, int id, Map<Integer, Integer> banlist) {
		return status(records, index) != 0 || banlist.containsKey(id);
	}

	static int owned(byte[] records, int[] ids, Map<Integer, Integer> banlist) {
		checkRecords(records);
		int owned = 0;
		for (int i = 0; i < CARD_COUNT; i++) if (copies(records, i) > 0 && collectible(records, i, ids[i], banlist)) owned++;
		return owned;
	}

	/**
	 * Raises every collectible card to at least the given number of copies. A new card gets the
	 * game's own "new" marker (0x02 in the low byte, as written when the shop hands out a card).
	 */
	static byte[] fill(byte[] records, int[] ids, Map<Integer, Integer> banlist, int minimum) {
		checkRecords(records);
		if (minimum < 1 || minimum > MAX_COPIES) throw new IllegalArgumentException("Exemplare");
		byte[] result = records.clone();
		for (int i = 0; i < CARD_COUNT; i++) {
			if (!collectible(records, i, ids[i], banlist)) continue;
			int count = copies(records, i);
			if (count >= minimum) continue;
			int at = i * 4;
			int flags = result[at] & 0xFF;
			if (count == 0 && (flags & 0x06) == 0) flags |= 0x02;
			result[at] = (byte)flags;
			result[at + 1] = (byte)((result[at + 1] & 0x80) | minimum);
		}
		return result;
	}

	/**
	 * Raises only the given cards to the given number of copies (deck recipes: "add missing cards", at most
	 * the three a deck can hold); every other record stays byte for byte, and no count goes down. A card
	 * that is not collectible (allowed 0 and not on the ban list) or unknown fails the whole edit.
	 */
	static byte[] ensure(byte[] records, int[] ids, Map<Integer, Integer> banlist, Map<Integer, Integer> needed) {
		checkRecords(records);
		byte[] result = records.clone();
		for (Map.Entry<Integer, Integer> entry : needed.entrySet()) {
			int index = Arrays.binarySearch(ids, entry.getKey());
			int minimum = entry.getValue();
			if (index < 0 || minimum < 1 || minimum > DECK_COPIES || !collectible(records, index, ids[index], banlist)) {
				throw new IllegalArgumentException("Karte " + entry.getKey());
			}
			int count = copies(records, index);
			if (count >= minimum) continue;
			int at = index * 4;
			int flags = result[at] & 0xFF;
			if (count == 0 && (flags & 0x06) == 0) flags |= 0x02;
			result[at] = (byte)flags;
			result[at + 1] = (byte)((result[at + 1] & 0x80) | minimum);
		}
		return result;
	}

	/** Copies the second records hold beyond the first (what ensure or fill added). */
	static int added(byte[] before, byte[] after) {
		checkRecords(before);
		checkRecords(after);
		int added = 0;
		for (int i = 0; i < CARD_COUNT; i++) added += Math.max(0, copies(after, i) - copies(before, i));
		return added;
	}

	enum ListState { GAME, LIFTED, OTHER }

	static ListState listState(byte[] records, int[] ids, Map<Integer, Integer> banlist) {
		checkRecords(records);
		boolean game = true, lifted = true;
		for (int i = 0; i < CARD_COUNT; i++) {
			Integer listed = banlist.get(ids[i]);
			if (listed == null) continue;
			int status = status(records, i);
			game &= status == listed;
			lifted &= status == 3;
		}
		return game ? ListState.GAME : lifted ? ListState.LIFTED : ListState.OTHER;
	}

	/** Lifts every listed card to three copies, or restores the game's list from the disc. */
	static byte[] applyList(byte[] records, int[] ids, Map<Integer, Integer> banlist, boolean lifted) {
		checkRecords(records);
		byte[] result = records.clone();
		for (int i = 0; i < CARD_COUNT; i++) {
			Integer listed = banlist.get(ids[i]);
			if (listed == null) continue;
			int at = i * 4 + 2;
			result[at] = (byte)((result[at] & ~3) | (lifted ? 3 : listed));
		}
		return result;
	}

	// --- Friendship (BOOT.BIN getter 0x53DD0, setter 0x53E08 with clamp 0..8000, records via 0x53C10) ---
	// 24-byte records from +0xFE0C indexed by character id; u16 friendship at +22. The story resets
	// characters 2..141 (140 entries, its character table) and caps additions per chapter with the
	// table in rel_story.prx at vaddr 0x2E528 (index = chapter byte at +0x1A270).
	static final int FRIENDS = 0xFE0C;
	static final int FRIEND_STRIDE = 24;
	static final int FRIEND_VALUE = 22;
	static final int FIRST_CHARACTER = 2;
	static final int CHARACTERS = 140;
	static final int FRIEND_BYTES = (FIRST_CHARACTER + CHARACTERS) * FRIEND_STRIDE;
	static final int MAX_FRIENDSHIP = 8000;
	static final int CHAPTER = 0x1A270;
	static final int CHAPTER_SIZE = 4;
	private static final int[] CHAPTER_CAPS = {0, 1000, 2000, 3000, 4000, 5000, 6000, 7000, 8000, 8000};
	static final int MAX_FRIEND_GAIN = 2000;

	/** The friendship cap of the running story chapter, or 0 outside the story. */
	static int friendshipCap(byte[] chapter) {
		if (chapter == null || chapter.length != CHAPTER_SIZE) return 0;
		int value = chapter[0] & 0xFF;
		return value >= 1 && value < CHAPTER_CAPS.length ? CHAPTER_CAPS[value] : 0;
	}


	static int friendship(byte[] block, int character) {
		checkFriends(block);
		return le(block).getShort(character * FRIEND_STRIDE + FRIEND_VALUE) & 0xFFFF;
	}

	/** Raises the given characters (or all with null) to the cap. Lower values only go up. */
	static byte[] raiseFriendship(byte[] block, int[] characters, int cap) {
		checkFriends(block);
		if (cap <= 0 || cap > MAX_FRIENDSHIP) throw new IllegalArgumentException("Freundschaftsgrenze");
		byte[] result = block.clone();
		ByteBuffer data = le(result);
		int first = FIRST_CHARACTER, last = FIRST_CHARACTER + CHARACTERS;
		for (int id = first; id < last; id++) {
			if (characters != null && !contains(characters, id)) continue;
			int at = id * FRIEND_STRIDE + FRIEND_VALUE;
			if ((data.getShort(at) & 0xFFFF) < cap) data.putShort(at, (short)cap);
		}
		return result;
	}

	private static boolean contains(int[] values, int value) {
		for (int v : values) if (v == value) return true;
		return false;
	}

	/** Multiplies friendship the story has just added, per character, within the chapter cap. */
	static final class FriendMultiplier {
		private byte[] last;

		/** Returns character id and new value pairs to write: {id, old, new, ...}, or null. */
		int[] observe(byte[] block, int cap, boolean continuous, int factor) {
			byte[] previous = last;
			last = block;
			if (block == null || previous == null || factor <= 1 || cap <= 0 || !continuous) return null;
			ByteBuffer before = le(previous), now = le(block);
			int[] changes = new int[CHARACTERS * 3];
			int n = 0;
			for (int id = FIRST_CHARACTER; id < FIRST_CHARACTER + CHARACTERS; id++) {
				int at = id * FRIEND_STRIDE + FRIEND_VALUE;
				int old = before.getShort(at) & 0xFFFF, value = now.getShort(at) & 0xFFFF;
				int gain = value - old;
				if (gain <= 0 || gain > MAX_FRIEND_GAIN || value > cap) continue;
				int target = (int)Math.min(cap, value + (long)gain * (factor - 1));
				if (target <= value) continue;
				changes[n++] = id;
				changes[n++] = value;
				changes[n++] = target;
			}
			return n == 0 ? null : Arrays.copyOf(changes, n);
		}

		/** Our own write: the next observation starts from it. */
		void wrote(int id, int value) {
			if (last == null) return;
			last = last.clone();
			le(last).putShort(id * FRIEND_STRIDE + FRIEND_VALUE, (short)value);
		}

		void reset() { last = null; }
	}

	static byte[] u16(int value) { return ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort((short)value).array(); }

	private static void checkFriends(byte[] block) {
		if (block == null || block.length != FRIEND_BYTES) throw new IllegalArgumentException("Freundschaftsblock");
	}

	// --- Booster packs (BOOT.BIN record accessor 0x533D4, state setter 0x53484, getter 0x534D8) ---
	// 48 records of 42 bytes from +0x16604. Byte 0 is 0xAA once the story initialised them. Bits 0-2
	// of byte 1: 0 hidden, 1 sold out, 2 on sale. rel_shop re-applies its chapter rules on entry, so
	// packs of later chapters show as sold out until the story reaches them.
	static final int BOOSTERS = 0x16604;
	static final int BOOSTER_STRIDE = 42;
	static final int BOOSTER_COUNT = 48;
	static final int BOOSTER_BYTES = BOOSTER_STRIDE * BOOSTER_COUNT;
	static final int BOOSTER_READY = 0xAA;

	static boolean boostersReady(byte[] records) {
		checkBoosters(records);
		for (int i = 0; i < BOOSTER_COUNT; i++) if ((records[i * BOOSTER_STRIDE] & 0xFF) != BOOSTER_READY) return false;
		return true;
	}

	static int boostersOnSale(byte[] records) {
		checkBoosters(records);
		int n = 0;
		for (int i = 0; i < BOOSTER_COUNT; i++) if ((records[i * BOOSTER_STRIDE + 1] & 7) == 2) n++;
		return n;
	}

	/** Puts every pack on sale like the game's own setter (keeps bit 2 and the upper bits). */
	static byte[] unlockBoosters(byte[] records) {
		if (!boostersReady(records)) throw new IllegalArgumentException("Booster noch nicht angelegt");
		byte[] result = records.clone();
		for (int i = 0; i < BOOSTER_COUNT; i++) {
			int at = i * BOOSTER_STRIDE + 1;
			int old = result[at] & 0xFF;
			result[at] = (byte)((old & ~7) | (old & 4) | 2);
		}
		return result;
	}

	private static void checkBoosters(byte[] records) {
		if (records == null || records.length != BOOSTER_BYTES) throw new IllegalArgumentException("Boosterdaten");
	}

	// --- Shop (rel_shop.prx, module modshop): u32 state machine at +0x2ADF0; 1 shelf, 7 checkout,
	// 8 opening animation, 9 result list. Cross during 8 is the game's own "open all packs". ---
	static final String SHOP_MODULE = "modshop";
	static final int SHOP_STATE = 0x2ADF0;
	static final int SHOP_OPENING = 8;

	static int shopState(byte[] watch) {
		return watch == null || watch.length != 4 ? -1 : le(watch).getInt(0);
	}

	private static void checkRecords(byte[] records) {
		if (records == null || records.length != CARD_BYTES) throw new IllegalArgumentException("Kartenbestand");
	}

	private static ByteBuffer le(byte[] data) { return ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN); }
}
