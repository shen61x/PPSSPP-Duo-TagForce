// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Read-only formats used by the localized catalog and HD art on ULES01183 1.02. */
public final class TagForce3Data {
	public static final String CARD_PATH = "disc0:/PSP_GAME/USRDIR/duelsys/cardinfo_ger.ehp";
	public static final String ART_PATH = "disc0:/PSP_GAME/USRDIR/card/cardj_a.cip";
	public static final String BOOT_PATH = "disc0:/PSP_GAME/SYSDIR/BOOT.BIN";
	/** Size of cardinfo_ger.ehp, the largest of the five card archives. */
	public static final int CATALOG_SIZE = 599616;
	public static final int ART_INDEX_SIZE = 0x88B0;
	public static final int JPEG_HEADER_OFFSET = 0x9D42C;
	public static final int JPEG_HEADER_SIZE = 160;
	private static final int SECTOR = 2048;
	private static final int MAX_TEXT = 8192;
	private static final int FIRST_CARD_ID = 3720;
	private static final Pattern TOKEN = Pattern.compile("\\$d(\\d{3})|\\$m(\\d{4})|\\$R([^\\s(]*)\\([^)]*\\)");
	/**
	 * The five card archives of the European disc. The order is the order of the term tables in
	 * TagForce3Terms and of cached card keys; gameCode is the game's own language number (save work area
	 * +0xFE04 bits 0-2, BOOT.BIN table at vaddr 0x74C88: 0 jpn, 1 eng, 2 ger, 3 fra, 4 ita, 5 spa).
	 */
	public enum Language {
		EN("eng", "E", "en", "English", 1, 532944, "5a3b872369b24b978077083c6e9593819edf1a60f543c295a063083d110cf9ab"),
		DE("ger", "G", "de", "Deutsch", 2, CATALOG_SIZE, "adf11d930c74e1cab8b5f954f96e12dc642036874c32d220a246156dc36774f0"),
		FR("fra", "F", "fr", "Français", 3, 591712, "3008aac641501b0cb2470ab38eb573d9b27ce6b157d9b0c2289d10f57075010b"),
		IT("ita", "I", "it", "Italiano", 4, 586768, "88320a5d7e023c4c9a5897f4050d80a2853c39479ff0365db9679bf14016f500"),
		ES("spa", "S", "es", "Español", 5, 584976, "053aaedf0c4892f2c66947c8b3728f9a1c6a3baa3227f4d12a2a93665ab2afa9");

		/** The choices of the settings, in their order: automatic (null), then Deutsch, English, Español, Français, Italiano. */
		public static final Language[] CHOICES = {null, DE, EN, ES, FR, IT};

		/** name: the language's own name, as the game's language screen shows it. */
		public final String archive, tag, name;
		final String suffix, hash;
		final int size, gameCode;

		Language(String code, String suffix, String tag, String name, int gameCode, int size, String hash) {
			archive = "cardinfo_" + code + ".ehp";
			this.suffix = suffix;
			this.tag = tag;
			this.name = name;
			this.gameCode = gameCode;
			this.size = size;
			this.hash = hash;
		}

		/** The emulator's UI language ("de_DE", "fr-FR", …); every other language gives English. */
		public static Language fromEmulator(String code) {
			if (code != null) {
				for (Language language : values()) {
					if (code.equals(language.tag) || code.startsWith(language.tag + "_") || code.startsWith(language.tag + "-")) return language;
				}
			}
			return EN;
		}

		/** The game's language number, or null for 0 (Japanese, not on this disc, also the value before boot) and 6/7. */
		public static Language fromGame(int code) {
			for (Language language : values()) if (language.gameCode == code) return language;
			return null;
		}

		/** A stored choice ("de", "en", "es", "fr", "it"), or null for "auto" and anything unknown. */
		public static Language fromTag(String tag) {
			for (Language language : values()) if (language.tag.equals(tag)) return language;
			return null;
		}

		/**
		 * The language the companion shows: the user's choice, else the game's own language, else the one
		 * seen last time, else the emulator's. A card archive that failed its check (missing, changed or
		 * damaged) falls back to English, so texts of two languages never mix.
		 */
		public static Language shown(Language chosen, Language game, Language remembered, String emulator,
				java.util.Set<Language> rejected) {
			Language wanted = chosen != null ? chosen : game != null ? game : remembered != null ? remembered : fromEmulator(emulator);
			return rejected != null && rejected.contains(wanted) ? EN : wanted;
		}

		String path() { return "disc0:/PSP_GAME/USRDIR/duelsys/" + archive; }
	}

	private TagForce3Data() {}

	public static final class Card {
		public final int id, attack, defense, level, category, attributeCode;
		public final String name, description, type, attribute;
		public final boolean monster;

		private Card(Language language, int id, String name, String description, int attack, int defense, int level,
				int attribute, int kind, int race, int subtype) {
			this.id = id;
			this.name = name;
			this.description = description;
			this.attack = attack;
			this.defense = defense;
			this.level = level;
			category = attribute == 8 ? 2 : attribute == 9 ? 3 : 1;
			monster = category == 1;
			attributeCode = monster ? attribute : 0;
			this.attribute = TagForce3Terms.attribute(language, attribute);
			this.type = TagForce3Terms.type(language, attribute, kind, race, subtype);
		}
	}

	/** Card data without the effect text, for deck statistics and search. */
	public static final class Brief {
		public final int id, category, race, kind, attribute, level, attack, defense;
		public final String name;

		Brief(int id, String name, int attribute, int kind, int race, int level, int attack, int defense) {
			this.id = id;
			this.name = name;
			category = attribute == 8 ? 2 : attribute == 9 ? 3 : 1;
			this.attribute = category == 1 ? attribute : 0;
			this.kind = category == 1 ? TagForce3Terms.kindIndex(kind) : 0;
			this.race = category == 1 ? TagForce3Terms.raceIndex(race) : 0;
			this.level = level;
			this.attack = attack;
			this.defense = defense;
		}

		public boolean fusion() { return kind == 3 || kind == 4; }
		public boolean ritual() { return kind == 5 || kind == 6; }
		public boolean synchro() { return kind == 15 || kind == 16; }
	}

	public static final class Catalog {
		private final ByteBuffer props, index, names, text, tree;
		private final Map<Integer, Integer> rows = new HashMap<>();
		private final String[] dictionary;
		private final Language language;

		public Catalog(byte[] bytes) { this(bytes, Language.DE); }

		public Catalog(byte[] bytes, Language language) {
			this.language = language;
			String suffix = language.suffix + ".bin";
			Map<String, ByteBuffer> files = archive(bytes);
			props = member(files, "CARD_Prop.bin");
			ByteBuffer ids = member(files, "CARD_IntID.bin");
			index = member(files, "CARD_Indx_" + suffix);
			names = member(files, "CARD_Name_" + suffix);
			text = member(files, "CARD_Desc_" + suffix);
			tree = member(files, "CARD_Huff_" + suffix);
			dictionary = dictionary(member(files, "DICT_" + suffix));
			int count = props.limit() / 8;
			if (count < 2 || count > 16384 || props.limit() % 8 != 0 || index.limit() < count * 8
					|| ids.limit() % 2 != 0 || ids.limit() / 2 > 16384 - FIRST_CARD_ID) {
				throw invalid("Kartentabelle");
			}
			for (int row = 1; row < count; row++) {
				int id = u16(props, row * 8) & 0x3FFF;
				int entry = (id - FIRST_CARD_ID) * 2;
				if (entry < 0 || entry >= ids.limit() || u16(ids, entry) != row || rows.put(id, row) != null) {
					throw invalid("Karten-ID");
				}
			}
			for (int entry = 0; entry < ids.limit(); entry += 2) {
				int row = u16(ids, entry);
				if (row != 0 && (row >= count || (u16(props, row * 8) & 0x3FFF) != FIRST_CARD_ID + entry / 2)) {
					throw invalid("Kartenzeile");
				}
			}
		}

		public int[] ids() {
			int[] ids = new int[rows.size()];
			int i = 0;
			for (int id : rows.keySet()) ids[i++] = id;
			Arrays.sort(ids);
			return ids;
		}

		public boolean hasCard(int id) { return rows.containsKey(id); }

		public Card card(int id) {
			Integer row = rows.get(id);
			if (row == null) return null;
			int at = row * 8;
			int value = u16(props, at);
			int atk = u8(props, at + 2);
			int def = u8(props, at + 3);
			int flags = u16(props, at + 4);
			// Compare the ten-point variants (e.g. 1750/2030) on TF3 EU.
			int attack = (atk & 0x7F) * 40 + (value >>> 14) * 10;
			int defense = def * 20 + (atk >>> 7) * 10;
			return new Card(language, id, name(row), expand(huffman(text, tree, index.getInt(at + 4))),
				attack == 5110 ? -1 : attack, defense == 5110 ? -1 : defense,
				(flags >>> 10) & 15, (flags >>> 6) & 15, flags & 63, u16(props, at + 6) & 63, flags >>> 14);
		}

		public Brief brief(int id) {
			Integer row = rows.get(id);
			if (row == null) return null;
			int at = row * 8;
			int value = u16(props, at);
			int atk = u8(props, at + 2);
			int def = u8(props, at + 3);
			int flags = u16(props, at + 4);
			int attack = (atk & 0x7F) * 40 + (value >>> 14) * 10;
			int defense = def * 20 + (atk >>> 7) * 10;
			return new Brief(id, name(row), (flags >>> 6) & 15, flags & 63, u16(props, at + 6) & 63, (flags >>> 10) & 15,
				attack == 5110 ? -1 : attack, defense == 5110 ? -1 : defense);
		}

		private String name(int row) {
			return utf16(names, index.getInt(row * 8));
		}

		private String expand(String description) {
			String current = description;
			for (int pass = 0; pass < 6; pass++) {
				Matcher matcher = TOKEN.matcher(current);
				if (!matcher.find()) return current.replace("\r", "");
				StringBuffer output = new StringBuffer();
				do {
					String replacement = matcher.group(3);
					if (matcher.group(1) != null) {
						int id = Integer.parseInt(matcher.group(1));
						if (id >= dictionary.length) throw invalid("Wörterbuchverweis");
						replacement = dictionary[id];
					} else if (matcher.group(2) != null) {
						Integer row = rows.get(Integer.parseInt(matcher.group(2)));
						if (row == null) throw invalid("Kartentext-Verweis");
						replacement = name(row);
					}
					matcher.appendReplacement(output, Matcher.quoteReplacement(replacement));
					if (output.length() > MAX_TEXT) throw invalid("Kartentextlänge");
				} while (matcher.find());
				matcher.appendTail(output);
				if (output.length() > MAX_TEXT) throw invalid("Kartentextlänge");
				current = output.toString();
			}
			throw invalid("Verschachtelter Kartentext");
		}
	}

	public static final class ArtIndex {
		private final ByteBuffer data;
		private final int first, last, length, start, sectors, total;

		public ArtIndex(byte[] prefix) {
			data = littleEndian(prefix);
			if (prefix.length < 48 || data.getInt(0) != 0x1A4A5043) throw invalid("CPJ-Kopf");
			total = data.getInt(4);
			length = data.getInt(16);
			first = data.getInt(20);
			last = data.getInt(24);
			start = data.getInt(28);
			sectors = data.getInt(32);
			if (total <= prefix.length || first <= 0 || first > last || last > 16383
					|| start != 48 || length < (last - first + 1) * 8 || length > prefix.length - start
					|| sectors != 80) throw invalid("CPJ-Index");
		}

		public int slotSize() { return sectors * SECTOR; }

		public void checkCoverage(Catalog catalog) {
			int count = 0;
			for (int id = first; id <= last; id++) {
				boolean present = slotOffset(id) >= 0;
				if (present != catalog.hasCard(id)) throw invalid("CPJ-Kartenzuordnung");
				if (present) count++;
			}
			if (count != catalog.rows.size()) throw invalid("CPJ-Kartenbestand");
		}

		public int slotOffset(int id) {
			if (id < first || id > last) return -1;
			int pointer = data.getInt(start + (id - first) * 8);
			if (pointer == 0) return -1;
			if (pointer < 0) {
				int alternate = pointer & 0x7FFFFFFF;
				int tableEnd = start + (last - first + 1) * 8;
				if (alternate < tableEnd || alternate > start + length - 8 || (alternate & 7) != 0) {
					throw invalid("CPJ-Alternativmotiv");
				}
				pointer = data.getInt(alternate) & 0x7FFFFFFF;
			}
			long offset = (long) pointer * SECTOR;
			if (offset < start + length || offset + slotSize() > total) throw invalid("CPJ-Bildbereich");
			return (int) offset;
		}
	}

	public static byte[] jpegHeader(byte[] encoded) {
		if (encoded.length != JPEG_HEADER_SIZE) throw invalid("JPEG-Dateikopf");
		byte[] header = encoded.clone();
		for (int i = 0; i < header.length; i++) header[i] ^= 0x5C;
		if (header[0] != (byte) 0xFF || header[1] != (byte) 0xD8
				|| header[2] != (byte) 0xFF || header[3] != (byte) 0xE0
				|| header[6] != 'J' || header[7] != 'F' || header[8] != 'I' || header[9] != 'F') {
			throw invalid("JPEG-Dateikopf");
		}
		return header;
	}

	public static byte[] jpeg(byte[] slot, byte[] header) {
		if (header.length != JPEG_HEADER_SIZE || slot.length < header.length + 16) throw invalid("JPEG-Bildslot");
		byte[] jpeg = slot.clone();
		int state = be16(jpeg, 158);
		System.arraycopy(header, 0, jpeg, 0, header.length);
		for (int i = header.length; i < jpeg.length; i++) {
			state = ((state * 0xC6A1 + 0x0D0F) >>> 1) & 0xFFFF;
			jpeg[i] ^= (byte) (state >>> 2);
		}
		if (u8(jpeg, 158) != 255 || u8(jpeg, 159) != 192
				|| u8(jpeg, 162) != 8 || be16(jpeg, 163) != 512 || be16(jpeg, 165) != 512) {
			throw invalid("JPEG-Bildmaße");
		}
		int pos = JPEG_HEADER_SIZE - 2;
		while (pos + 4 < jpeg.length && u8(jpeg, pos) == 0xFF) {
			int marker = u8(jpeg, pos + 1);
			int size = be16(jpeg, pos + 2);
			if (size < 2 || size > jpeg.length - pos - 2) throw invalid("JPEG-Segment");
			pos += 2 + size;
			if (marker == 0xDA) {
				for (; pos + 1 < jpeg.length; pos++) {
					if (u8(jpeg, pos) == 0xFF && u8(jpeg, pos + 1) == 0xD9) return Arrays.copyOf(jpeg, pos + 2);
				}
			}
		}
		throw invalid("JPEG-Endmarke");
	}

	private static Map<String, ByteBuffer> archive(byte[] bytes) {
		ByteBuffer data = littleEndian(bytes);
		if (bytes.length < 16 || data.getInt(0) != 0x03504845 || data.getInt(4) != bytes.length
				|| data.getInt(8) != 0x20544F4E) throw invalid("EHP-Kopf");
		int count = data.getInt(12);
		if (count < 1 || count > 64 || count * 8 > bytes.length - 16) throw invalid("EHP-Verzeichnis");
		Map<String, ByteBuffer> result = new HashMap<>();
		for (int i = 0; i < count; i++) {
			int name = data.getInt(16 + i * 8);
			int offset = data.getInt(20 + i * 8);
			check(data, name, 5);
			int end = name;
			while (end < bytes.length && end - name < 64 && bytes[end] != 0) end++;
			check(data, end, 5);
			if (bytes[end] != 0) throw invalid("EHP-Name");
			int len = data.getInt(end + 1);
			check(data, offset, len);
			String key = new String(bytes, name, end - name, StandardCharsets.US_ASCII);
			ByteBuffer content = ByteBuffer.wrap(bytes, offset, len).slice().order(ByteOrder.LITTLE_ENDIAN);
			if (result.put(key, content) != null) throw invalid("EHP-Duplikat");
		}
		return result;
	}

	private static ByteBuffer member(Map<String, ByteBuffer> files, String name) {
		ByteBuffer data = files.get(name);
		if (data == null) throw invalid(name);
		return data;
	}

	private static String[] dictionary(ByteBuffer data) {
		check(data, 0, 12);
		int count = data.getInt(0);
		int index = data.getInt(4);
		int strings = data.getInt(8);
		if (count < 0 || count > 1000 || strings < 0 || strings > data.limit()) throw invalid("DICT-Kopf");
		check(data, index, count * 4);
		String[] result = new String[count];
		for (int i = 0; i < count; i++) {
			int offset = data.getInt(index + i * 4);
			if (offset < 0 || offset > data.limit() - strings) throw invalid("DICT-Textbereich");
			result[i] = utf16(data, strings + offset);
		}
		return result;
	}

	private static String huffman(ByteBuffer data, ByteBuffer tree, int bit) {
		if (bit < 0) throw invalid("Huffman-Position");
		StringBuilder text = new StringBuilder();
		for (int n = 0; n < MAX_TEXT; n++) {
			int node = 0;
			int depth = 0;
			while (true) {
				check(tree, node, 4);
				if (tree.getInt(node) == 0) break;
				if (++depth > 64 || (bit >>> 3) >= data.limit()) throw invalid("Huffman-Baum oder -Daten");
				int direction = (u8(data, bit >>> 3) >>> (7 - (bit & 7))) & 1;
				node = u16(tree, node + 2 * direction);
				bit++;
			}
			check(tree, node + 4, 2);
			char next = tree.getChar(node + 4);
			if (next == 0) return text.toString();
			text.append(next);
		}
		throw invalid("Huffman-Textlänge");
	}

	private static String utf16(ByteBuffer data, int offset) {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < MAX_TEXT; i++) {
			check(data, offset, 2);
			char next = data.getChar(offset);
			if (next == 0) return text.toString();
			text.append(next);
			offset += 2;
		}
		throw invalid("UTF-16-Textlänge");
	}

	private static ByteBuffer littleEndian(byte[] data) { return ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN); }
	private static int u8(ByteBuffer b, int at) { return b.get(at) & 255; }
	private static int u16(ByteBuffer b, int at) { return b.getShort(at) & 65535; }
	private static int u8(byte[] b, int at) { return b[at] & 255; }
	private static int be16(byte[] b, int at) { return u8(b, at) * 256 + u8(b, at + 1); }

	private static void check(ByteBuffer data, int start, int length) {
		if (start < 0 || length < 0 || start > data.limit() || length > data.limit() - start) {
			throw invalid("Lesebereich");
		}
	}

	private static IllegalArgumentException invalid(String field) {
		return new IllegalArgumentException("Ungültige TF3-Daten: " + field);
	}
}
