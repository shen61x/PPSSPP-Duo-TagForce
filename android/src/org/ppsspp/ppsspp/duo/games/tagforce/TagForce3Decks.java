// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Data.Language;

/**
 * Deck database of ULES01183 1.02: the character recipes from BOOT.BIN and the player's own decks
 * from the save work area. Android-free and read-only.
 *
 * Evidence (ANALYSE.md, "Deck-Datenbank"): BOOT.BIN (`modehsys`, file offset = vaddr + 0x54) holds an
 * EHP archive with RCP000.ydc … RCP660.ydc and recipe_name_?.bin. The loader at vaddr 0x583DC formats
 * "RCP%03d.ydc" for recipe numbers below 462 (0x582DC) and copies main, extra and side deck into a
 * 192-byte deck block; the name comes from recipe_name_?.bin at the same number (0x58314). RCP462 and
 * above are never requested and stay out. Owners: 126 rows (u32 character, first recipe, count) at
 * vaddr 0x111F28; character names: route table at vaddr 0xA6510 (148 bytes, name index at +64) into
 * chr_name_?.bin. Booster packs: 47 rows (u32 group table, u32, u32) at vaddr 0xA2650, each group a
 * (u32 card list, u32 count) pair, the lists stored right before their group table.
 */
final class TagForce3Decks {
	static final int VADDR = 0x54;
	static final int RECIPE_ARCHIVE = 0xD3834, RECIPE_ARCHIVE_SIZE = 162032;
	static final int CHARACTER_NAMES = 0xFEA04, CHARACTER_NAMES_SIZE = 60368;
	static final int PACK_NAMES = 0x10D5D4, PACK_NAMES_SIZE = 11888;
	static final int OWNERS = 0x111F28 + VADDR, OWNER_ROWS = 126, OWNER_ROW = 16;
	static final int ROUTES = 0xA6510 + VADDR, ROUTE_ROWS = 174, ROUTE_ROW = 148, ROUTE_NAME = 64;
	static final int FAVORITES = 0x1110B8 + VADDR;
	static final int PACKS = 0xA2650 + VADDR, PACK_ROWS = 47, PACK_ROW = 12;
	/** Larger lists are the game's collection packs, not a booster with a fixed card list. */
	static final int MAX_PACK_CARDS = 400;
	static final int RECIPES = 462;
	static final int MAIN_MAX = 60, EXTRA_MAX = 15, SIDE_MAX = 15;
	static final int PLAYER = 1;
	/**
	 * Characters whose neutral face is on the disc: the route table's internal name (variant 0) equals a
	 * file field/faceicon/mini_bup_NAME.gim of the ISO listing (43 of 125). The atlas holds 4 × 3 faces
	 * of 30 × 40 pixels; the first one is neutral. Others get their initials.
	 */
	static final java.util.Set<String> FACES = new java.util.HashSet<>(Arrays.asList(
		"judai_0", "syou_0", "manjoume_0", "ryo_0", "rei_0", "asuka_0", "misawa_0", "kenzan_0", "edo_0", "johann_0", "saioh_0",
		"mizuchi_0", "napoleon_0", "ammon_0", "jim_0", "obrien_0", "cobra_0", "cronos_0", "fubuki_0", "taizan_0", "junko_0",
		"momoe_0", "buramaji_girl_0", "jinzo_0", "seiko_0", "tome_0", "chosaku_0", "syouji_0", "ayukawa_0", "boy_0", "sarah_0",
		"titan_0", "meikyu_old_0", "meikyu_young_0", "daitokuji_0", "kamyura_0", "taniya_0", "zarugu_0", "abidos_0",
		"kagemaru_0", "hayato_0", "yubel_0", "fujiwara_0"));
	static final int FACE_WIDTH = 30, FACE_HEIGHT = 40;

	/** Deck block of the save and of the duel setup: u32 main, side, extra; then the three card lists. */
	static final int BLOCK_SIZE = 192, BLOCK_MAIN = 12, BLOCK_SIDE = 132, BLOCK_EXTRA = 162;
	/** User recipes: 50 × 372 bytes from save + 0x20 (BOOT 0x5200C; rel_recipeviewer loops 0..49). */
	static final int OWN_FIRST = 0x20, OWN_STRIDE = 0x174, OWN_SLOTS = 50, OWN_USED = 0, OWN_NAME = 4, OWN_BLOCK = 0x54;
	/** The deck the player duels with: 364-byte record, name at 0x4A40, deck block at 0x4A80 (BOOT 0x52780). */
	static final int CURRENT_NAME = 0x4A40, CURRENT_BLOCK = 0x4A80;
	static final int NAME_BYTES = 64;
	/** One read of the save covers all user recipes and the current deck. */
	static final int OWN_READ = OWN_FIRST, OWN_READ_SIZE = CURRENT_BLOCK + BLOCK_SIZE - OWN_FIRST;
	/** Keys: recipes 0..461, the current deck, user recipes. */
	static final int CURRENT_KEY = 1000, OWN_KEY = 1001;

	private TagForce3Decks() {}

	static final class Deck {
		final int key, owner;
		final String ownName;
		final int[] main, extra, side, favorites;

		Deck(int key, int owner, String ownName, int[] main, int[] extra, int[] side, int[] favorites) {
			this.key = key;
			this.owner = owner;
			this.ownName = ownName;
			this.main = main;
			this.extra = extra;
			this.side = side;
			this.favorites = favorites;
		}

		boolean own() { return key >= CURRENT_KEY; }
		int size() { return main.length + extra.length + side.length; }

		int[] all() {
			int[] all = Arrays.copyOf(main, size());
			System.arraycopy(extra, 0, all, main.length, extra.length);
			System.arraycopy(side, 0, all, main.length + extra.length, side.length);
			return all;
		}
	}

	static final class Pack {
		final int index;
		final int[] cards;

		Pack(int index, int[] cards) {
			this.index = index;
			this.cards = cards;
		}
	}

	/** Recipes, owners, names in both languages and booster lists. */
	static final class Database {
		final Deck[] recipes;
		final int[] owners;
		final Pack[] packs;
		private final EnumMapLike<String[]> recipeNames, characterNames, packNames;
		private final List<Map<Integer, String>> ownerNames = new ArrayList<>();
		private final Map<Integer, String> routes;
		private Map<Integer, int[]> packsByCard;

		Database(Deck[] recipes, int[] owners, Pack[] packs, EnumMapLike<String[]> recipeNames,
				EnumMapLike<String[]> characterNames, EnumMapLike<String[]> packNames, Map<Integer, Integer> ownerNameIndex,
				Map<Integer, String> routes) {
			this.routes = routes;
			this.recipes = recipes;
			this.owners = owners;
			this.packs = packs;
			this.recipeNames = recipeNames;
			this.characterNames = characterNames;
			this.packNames = packNames;
			for (Language language : Language.values()) {
				Map<Integer, String> names = new HashMap<>();
				String[] table = characterNames.get(language);
				for (Map.Entry<Integer, Integer> entry : ownerNameIndex.entrySet()) {
					if (entry.getValue() < table.length) names.put(entry.getKey(), table[entry.getValue()]);
				}
				ownerNames.add(names);
			}
		}

		String deckName(Language language, Deck deck) {
			if (deck.own()) return deck.ownName;
			return recipeNames.get(language)[deck.key];
		}

		/** Owner name, or "" for own decks and unknown characters. */
		String ownerName(Language language, int owner) {
			String name = ownerNames.get(language.ordinal()).get(owner);
			return name == null ? "" : name;
		}

		String packName(Language language, Pack pack) {
			String[] names = packNames.get(language);
			return pack.index < names.length ? names[pack.index] : "";
		}

		/** The boosters whose fixed card list holds the card (empty if none). */
		synchronized int[] packsFor(int card) {
			if (packsByCard == null) {
				Map<Integer, List<Integer>> lists = new HashMap<>();
				for (int p = 0; p < packs.length; p++) {
					for (int id : packs[p].cards) {
						List<Integer> list = lists.computeIfAbsent(id, k -> new ArrayList<>());
						if (list.isEmpty() || list.get(list.size() - 1) != p) list.add(p);
					}
				}
				Map<Integer, int[]> result = new HashMap<>();
				for (Map.Entry<Integer, List<Integer>> entry : lists.entrySet()) {
					result.put(entry.getKey(), entry.getValue().stream().mapToInt(Integer::intValue).toArray());
				}
				packsByCard = result;
			}
			int[] found = packsByCard.get(card);
			return found == null ? new int[0] : found;
		}

		/** Disc path of the owner's face atlas, or null if the disc has none for it. */
		String portraitPath(int owner) {
			String route = routes.get(owner);
			return route != null && FACES.contains(route) ? "disc0:/PSP_GAME/USRDIR/field/faceicon/mini_bup_" + route + ".gim" : null;
		}

		/** Recipe numbers of one owner, in the game's order. */
		int[] recipesOf(int owner) {
			for (int row = 0; row < owners.length; row += 3) {
				if (owners[row] == owner) {
					int[] result = new int[owners[row + 2]];
					for (int i = 0; i < result.length; i++) result[i] = owners[row + 1] + i;
					return result;
				}
			}
			return new int[0];
		}
	}

	/** Two-language table without java.util.EnumMap generics noise. */
	static final class EnumMapLike<T> {
		private final Object[] values = new Object[Language.values().length];

		void put(Language language, T value) { values[language.ordinal()] = value; }

		@SuppressWarnings("unchecked")
		T get(Language language) { return (T)values[language.ordinal()]; }
	}

	// --- BOOT.BIN ---

	/** Parses the database from the whole (fingerprint-checked) BOOT.BIN. Throws IllegalArgumentException. */
	static Database parse(byte[] boot) {
		if (boot == null || boot.length < PACK_NAMES + PACK_NAMES_SIZE) throw invalid("BOOT-Größe");
		Map<String, ByteBuffer> recipesArchive = archive(boot, RECIPE_ARCHIVE, RECIPE_ARCHIVE_SIZE, 700);
		Map<String, ByteBuffer> charArchive = archive(boot, CHARACTER_NAMES, CHARACTER_NAMES_SIZE, 8);
		Map<String, ByteBuffer> packArchive = archive(boot, PACK_NAMES, PACK_NAMES_SIZE, 8);
		ByteBuffer b = le(boot);

		int[] owners = new int[OWNER_ROWS * 3];
		boolean[] covered = new boolean[RECIPES];
		int[] ownerOf = new int[RECIPES];
		for (int row = 0; row < OWNER_ROWS; row++) {
			int at = OWNERS + row * OWNER_ROW;
			int owner = b.getInt(at), first = b.getInt(at + 4), count = b.getInt(at + 8);
			if (owner != row + 1 || first < 0 || count < 1 || count > 16 || first + count > RECIPES) throw invalid("Rezeptbesitzer");
			for (int r = first; r < first + count; r++) {
				if (covered[r]) throw invalid("Rezept doppelt zugeordnet");
				covered[r] = true;
				ownerOf[r] = owner;
			}
			owners[row * 3] = owner;
			owners[row * 3 + 1] = first;
			owners[row * 3 + 2] = count;
		}
		for (boolean c : covered) if (!c) throw invalid("Rezept ohne Besitzer");

		Deck[] recipes = new Deck[RECIPES];
		for (int r = 0; r < RECIPES; r++) {
			ByteBuffer file = recipesArchive.get(String.format(Locale.ROOT, "RCP%03d.ydc", r));
			if (file == null) throw invalid("RCP" + r);
			recipes[r] = ydc(file, r, ownerOf[r], favorites(b, r));
		}

		EnumMapLike<String[]> recipeNames = new EnumMapLike<>(), characterNames = new EnumMapLike<>(), packNames = new EnumMapLike<>();
		for (Language language : Language.values()) {
			String suffix = language.suffix.toLowerCase(Locale.ROOT) + ".bin";
			String[] names = strings(member(recipesArchive, "recipe_name_" + suffix));
			if (names.length < RECIPES) throw invalid("Rezeptnamen");
			recipeNames.put(language, names);
			characterNames.put(language, strings(member(charArchive, "chr_name_" + suffix)));
			packNames.put(language, packStrings(member(packArchive, "pack_name_str_" + suffix)));
		}

		Map<Integer, Integer> ownerNameIndex = new HashMap<>();
		Map<Integer, String> routes = new HashMap<>();
		for (int row = 0; row < ROUTE_ROWS; row++) {
			int at = ROUTES + row * ROUTE_ROW;
			check(b, at, ROUTE_ROW);
			int id = b.getShort(at) & 0xFFFF;
			int nameIndex = b.getInt(at + ROUTE_NAME);
			if ((id >>> 8) == 0 && ownerNameIndex.putIfAbsent(id & 0xFF, nameIndex) == null) {
				routes.put(id & 0xFF, ascii(b, b.getInt(at + 4) + VADDR).toLowerCase(Locale.ROOT));
			}
		}
		for (int row = 0; row < OWNER_ROWS; row++) {
			Integer index = ownerNameIndex.get(owners[row * 3]);
			if (index == null || index < 0 || index >= characterNames.get(Language.DE).length) throw invalid("Charaktername");
		}
		return new Database(recipes, owners, packs(b), recipeNames, characterNames, packNames, ownerNameIndex, routes);
	}

	private static Deck ydc(ByteBuffer file, int key, int owner, int[] favorites) {
		if (file.limit() < 14 || file.getInt(0) != 0xCCCCCC01) throw invalid("YDC-Kopf");
		int at = 8;
		int[][] sections = new int[3][];
		int[] limits = {MAIN_MAX, EXTRA_MAX, SIDE_MAX};
		for (int s = 0; s < 3; s++) {
			check(file, at, 2);
			int count = file.getShort(at) & 0xFFFF;
			at += 2;
			if (count > limits[s]) throw invalid("YDC-Anzahl");
			check(file, at, count * 2);
			sections[s] = new int[count];
			for (int i = 0; i < count; i++) sections[s][i] = file.getShort(at + 2 * i) & 0xFFFF;
			at += count * 2;
		}
		if (at != file.limit() || sections[0].length < 20) throw invalid("YDC-Länge");
		return new Deck(key, owner, null, sections[0], sections[1], sections[2], favorites);
	}

	/** The recipe's favourite cards (vaddr 0x1110B8: u32 count, u32 list); none for most recipes. */
	private static int[] favorites(ByteBuffer b, int recipe) {
		int at = FAVORITES + recipe * 8;
		check(b, at, 8);
		int count = b.getInt(at), list = b.getInt(at + 4);
		if (count <= 0 || count > 8 || list <= 0) return new int[0];
		int offset = list + VADDR;
		check(b, offset, count * 2);
		int[] cards = new int[count];
		for (int i = 0; i < count; i++) cards[i] = b.getShort(offset + 2 * i) & 0xFFFF;
		return cards;
	}

	/** Boosters with a fixed card list: groups stored back to back right before their group table. */
	private static Pack[] packs(ByteBuffer b) {
		List<Pack> packs = new ArrayList<>();
		for (int p = 0; p < PACK_ROWS; p++) {
			int at = PACKS + p * PACK_ROW;
			check(b, at, PACK_ROW);
			int table = b.getInt(at) + VADDR;
			List<int[]> groups = new ArrayList<>();
			int expected = -1, total = 0;
			boolean valid = true;
			for (int g = 0; g < 8 && table > 0 && table + 8 * g + 8 <= b.limit(); g++) {
				int list = b.getInt(table + 8 * g), count = b.getInt(table + 8 * g + 4);
				if (list <= 0 || count <= 0 || count > 4000 || list + VADDR + 2L * count > b.limit()) break;
				int start = list + VADDR;
				if (expected >= 0 && start != expected) break;
				int[] cards = new int[count];
				for (int i = 0; i < count; i++) cards[i] = b.getShort(start + 2 * i) & 0xFFFF;
				groups.add(cards);
				total += count;
				expected = (start + 2 * count + 3) & ~3;
			}
			if (groups.isEmpty() || expected != table) valid = false;
			if (!valid || total > MAX_PACK_CARDS) continue;
			int[] cards = new int[total];
			int n = 0;
			for (int[] group : groups) {
				System.arraycopy(group, 0, cards, n, group.length);
				n += group.length;
			}
			packs.add(new Pack(p, cards));
		}
		return packs.toArray(new Pack[0]);
	}

	// --- Save work area ---

	/**
	 * The player's decks from one read of OWN_READ_SIZE bytes at save + OWN_READ: the current deck first,
	 * then the used user recipe slots. Slots with impossible counts are skipped; card ids are checked by
	 * the caller against the catalog. Throws IllegalArgumentException for a block of the wrong size.
	 */
	static List<Deck> ownDecks(byte[] block, String currentFallback) {
		if (block == null || block.length != OWN_READ_SIZE) throw invalid("Spielstandausschnitt");
		ByteBuffer b = le(block);
		List<Deck> decks = new ArrayList<>();
		Deck current = deckBlock(b, CURRENT_BLOCK - OWN_READ, CURRENT_KEY, name(b, CURRENT_NAME - OWN_READ, currentFallback));
		if (current != null) decks.add(current);
		for (int slot = 0; slot < OWN_SLOTS; slot++) {
			int at = OWN_FIRST - OWN_READ + slot * OWN_STRIDE;
			if (b.getInt(at + OWN_USED) == 0) continue;
			Deck deck = deckBlock(b, at + OWN_BLOCK, OWN_KEY + slot, name(b, at + OWN_NAME, ""));
			if (deck != null) decks.add(deck);
		}
		return decks;
	}

	private static Deck deckBlock(ByteBuffer b, int at, int key, String name) {
		int main = b.getInt(at), side = b.getInt(at + 4), extra = b.getInt(at + 8);
		if (main < 1 || main > MAIN_MAX || side < 0 || side > SIDE_MAX || extra < 0 || extra > EXTRA_MAX) return null;
		return new Deck(key, 0, name, ids(b, at + BLOCK_MAIN, main), ids(b, at + BLOCK_EXTRA, extra),
			ids(b, at + BLOCK_SIDE, side), new int[0]);
	}

	private static int[] ids(ByteBuffer b, int at, int count) {
		int[] ids = new int[count];
		for (int i = 0; i < count; i++) ids[i] = b.getShort(at + 2 * i) & 0xFFFF;
		return ids;
	}

	private static String name(ByteBuffer b, int at, String fallback) {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < NAME_BYTES / 2; i++) {
			char c = b.getChar(at + 2 * i);
			if (c == 0) break;
			text.append(Character.isISOControl(c) ? ' ' : c);
		}
		String result = text.toString().trim();
		return result.isEmpty() ? fallback : result;
	}

	/** Copies of each card in the collection (CARDS block, index = position in ascending card id). */
	static int copies(byte[] records, int[] ids, int card) {
		if (records == null || ids == null) return -1;
		int index = Arrays.binarySearch(ids, card);
		if (index < 0 || records.length < (index + 1) * 4) return -1;
		return (records[index * 4 + 1] & 0x7F);
	}

	// --- Statistics and groups ---

	enum Strategy { FUSION, SYNCHRO, RITUAL, NONE }

	/** Main deck kinds, extra deck strategies and the dominant monster type and attribute. */
	static final class Summary {
		final int monsters, spells, traps, extraFusion, extraSynchro, rituals;
		/** Race index (TagForce3Terms) and attribute code of at least 40 % of the main deck's monsters, or 0. */
		final int race, attribute;
		/** Card name series (first word) with at least 6 monster copies, or "". */
		final String series;
		final int cover;

		Summary(int monsters, int spells, int traps, int extraFusion, int extraSynchro, int rituals, int race,
				int attribute, String series, int cover) {
			this.monsters = monsters;
			this.spells = spells;
			this.traps = traps;
			this.extraFusion = extraFusion;
			this.extraSynchro = extraSynchro;
			this.rituals = rituals;
			this.race = race;
			this.attribute = attribute;
			this.series = series;
			this.cover = cover;
		}

		List<Strategy> strategies() {
			List<Strategy> list = new ArrayList<>();
			if (extraFusion > 0) list.add(Strategy.FUSION);
			if (extraSynchro > 0) list.add(Strategy.SYNCHRO);
			if (rituals > 0) list.add(Strategy.RITUAL);
			if (list.isEmpty()) list.add(Strategy.NONE);
			return list;
		}
	}

	/** Light card data for statistics (no effect text). */
	interface Briefs { TagForce3Data.Brief brief(int id); }

	/** Words that start enough catalog names to count as a card series (per language). */
	static Map<String, Integer> seriesWords(Iterable<TagForce3Data.Brief> catalog) {
		Map<String, Integer> counts = new HashMap<>();
		for (TagForce3Data.Brief card : catalog) {
			String word = firstWord(card.name);
			if (!word.isEmpty()) counts.merge(word, 1, Integer::sum);
		}
		Map<String, Integer> series = new HashMap<>();
		for (Map.Entry<String, Integer> entry : counts.entrySet()) {
			if (entry.getValue() >= 4 && seriesCandidate(entry.getKey())) series.put(entry.getKey(), entry.getValue());
		}
		return series;
	}

	/**
	 * Articles, adjectives and plain nouns that start the names of unrelated cards ("Dunkler", "Dark",
	 * "König"). Reviewed against the first words of both catalogs; everything else that starts at least
	 * four names counts as a series.
	 */
	private static final java.util.Set<String> NOT_SERIES = new java.util.HashSet<>(Arrays.asList(
		"Dunkler", "Dunkle", "Dunkles", "Finsterer", "Finstere", "Finsteres", "Mystischer", "Mystische", "Mystisches",
		"Böser", "Böse", "Magischer", "Magische", "Magisches", "Großer", "Große", "Schwarzer", "Schwarze", "Weißer",
		"Weiße", "Kleiner", "Geflügelter", "Außerirdischer", "König", "Königin", "Königliche", "Königlicher",
		"Legendärer", "Letzter", "Leuchtender", "Fliegender", "Rasender", "Göttlicher", "Mechanischer", "Bewaffneter",
		"Verrückter", "Schweigsamer", "Freier", "Ultimatives", "Antiker", "Antike", "Arkane", "Spiritistische",
		"Amazonische", "Blauäugiger", "Rotäugiger", "Verpuppter", "Vulkanische", "Vulkanischer", "Super", "Maske",
		"Fluch", "Seele", "Licht", "Falle", "Attribut", "Buch", "Schwert", "Rüstung", "Rückkehr", "Geist", "Krieger",
		"Meister", "Wächter", "Chaos", "Phantom",
		"The", "Dark", "Ancient", "Mystic", "Mystical", "Black", "White", "Red", "Blue", "Great", "Giant", "Evil",
		"Magical", "Magic", "Little", "King", "Queen", "Royal", "Legendary", "Ultimate", "Mad", "Flying", "Winged",
		"Armed", "Mechanical", "Final", "Divine", "Holy", "Sacred", "Grand", "Masked", "Silent", "Shining", "Dragon",
		"Card", "Monster", "Spell", "Trap", "Attribute", "Curse", "Soul", "Light", "Mask", "Book", "Sword", "Armor",
		"Return", "Spirit", "Warrior", "Master", "Guardian", "Chaos", "Phantom", "Cursed", "Crimson", "Blue-Eyes",
		"Red-Eyes", "Alien", "Arcana", "Amazoness", "Clear", "Metal", "Familiar", "Psychic", "Zombie"));

	private static boolean seriesCandidate(String word) {
		return word.length() >= 4 && Character.isUpperCase(word.charAt(0)) && !NOT_SERIES.contains(word);
	}

	static String firstWord(String name) {
		if (name == null) return "";
		String[] words = name.split("[\\s\\-,„“\"!.:]+");
		for (String word : words) if (!word.isEmpty()) return word;
		return "";
	}

	static Summary summarize(Deck deck, Briefs briefs, Map<String, Integer> seriesWords) {
		int monsters = 0, spells = 0, traps = 0, fusion = 0, synchro = 0, rituals = 0;
		Map<Integer, Integer> races = new HashMap<>(), attributes = new HashMap<>();
		Map<String, Integer> series = new LinkedHashMap<>();
		int cover = 0, coverScore = -1;
		for (int id : deck.main) {
			TagForce3Data.Brief card = briefs.brief(id);
			if (card == null) continue;
			if (card.category == 2) spells++;
			else if (card.category == 3) traps++;
			else {
				monsters++;
				races.merge(card.race, 1, Integer::sum);
				attributes.merge(card.attribute, 1, Integer::sum);
				if (card.ritual()) rituals++;
				String word = firstWord(card.name);
				if (seriesWords.containsKey(word)) series.merge(word, 1, Integer::sum);
				int score = card.level * 10000 + Math.max(0, card.attack);
				if (score > coverScore) {
					coverScore = score;
					cover = id;
				}
			}
		}
		for (int id : deck.extra) {
			TagForce3Data.Brief card = briefs.brief(id);
			if (card == null) continue;
			if (card.fusion()) fusion++;
			if (card.synchro()) synchro++;
			String word = firstWord(card.name);
			if (seriesWords.containsKey(word)) series.merge(word, 1, Integer::sum);
		}
		if (deck.favorites.length > 0) cover = deck.favorites[0];
		String bestSeries = "";
		int bestCount = 5;
		for (Map.Entry<String, Integer> entry : series.entrySet()) {
			if (entry.getValue() > bestCount) {
				bestCount = entry.getValue();
				bestSeries = entry.getKey();
			}
		}
		return new Summary(monsters, spells, traps, fusion, synchro, rituals, dominant(races, monsters),
			dominant(attributes, monsters), bestSeries, cover != 0 ? cover : deck.main.length > 0 ? deck.main[0] : 0);
	}

	private static int dominant(Map<Integer, Integer> counts, int total) {
		int best = 0, bestCount = 0;
		for (Map.Entry<Integer, Integer> entry : counts.entrySet()) {
			if (entry.getValue() > bestCount || (entry.getValue() == bestCount && entry.getKey() < best)) {
				best = entry.getKey();
				bestCount = entry.getValue();
			}
		}
		return total > 0 && bestCount * 10 >= total * 4 ? best : 0;
	}

	/** Summaries of all recipes and folded card names for the search, in one catalog language. */
	static final class Index {
		final Summary[] summaries;
		final Map<Integer, String> names;
		final Map<String, Integer> series;

		Index(Summary[] summaries, Map<Integer, String> names, Map<String, Integer> series) {
			this.summaries = summaries;
			this.names = names;
			this.series = series;
		}

		Summary summary(Deck deck, Briefs briefs) {
			return !deck.own() && deck.key < summaries.length ? summaries[deck.key] : summarize(deck, briefs, series);
		}
	}

	/** Builds the index on a worker: about 1,500 distinct cards, no effect texts. */
	static Index index(Database database, TagForce3Data.Catalog catalog) {
		Map<Integer, TagForce3Data.Brief> cache = new HashMap<>();
		Briefs briefs = id -> cache.computeIfAbsent(id, catalog::brief);
		List<TagForce3Data.Brief> all = new ArrayList<>();
		for (int id : catalog.ids()) all.add(briefs.brief(id));
		Map<String, Integer> series = seriesWords(all);
		Summary[] summaries = new Summary[database.recipes.length];
		Map<Integer, String> names = new HashMap<>();
		for (int r = 0; r < summaries.length; r++) {
			Deck deck = database.recipes[r];
			summaries[r] = summarize(deck, briefs, series);
			for (int id : deck.all()) {
				TagForce3Data.Brief card = briefs.brief(id);
				if (card != null) names.putIfAbsent(id, fold(card.name));
			}
		}
		return new Index(summaries, names, series);
	}

	/** Distinct cards of a section with their copies, in first-seen order. */
	static int[][] counted(int[] cards) {
		Map<Integer, Integer> counts = new LinkedHashMap<>();
		for (int id : cards) counts.merge(id, 1, Integer::sum);
		int[][] result = new int[counts.size()][];
		int i = 0;
		for (Map.Entry<Integer, Integer> entry : counts.entrySet()) result[i++] = new int[] {entry.getKey(), entry.getValue()};
		return result;
	}

	/** Search text: lower case without accents, for "ä" = "a" matching on both sides. */
	static String fold(String text) {
		String lower = text == null ? "" : text.toLowerCase(Locale.ROOT);
		return java.text.Normalizer.normalize(lower, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+", "").replace('ß', 's');
	}

	// --- Archive helpers ---

	private static Map<String, ByteBuffer> archive(byte[] boot, int offset, int size, int maxEntries) {
		check(le(boot), offset, size);
		ByteBuffer data = ByteBuffer.wrap(boot, offset, size).slice().order(ByteOrder.LITTLE_ENDIAN);
		if (data.getInt(0) != 0x03504845 || data.getInt(4) != size || data.getInt(8) != 0x20544F4E) throw invalid("EHP-Kopf");
		int count = data.getInt(12);
		if (count < 1 || count > maxEntries || 16 + count * 8 > size) throw invalid("EHP-Verzeichnis");
		Map<String, ByteBuffer> result = new HashMap<>();
		for (int i = 0; i < count; i++) {
			int name = data.getInt(16 + i * 8), at = data.getInt(20 + i * 8);
			check(data, name, 1);
			int end = name;
			while (end < size && end - name < 64 && data.get(end) != 0) end++;
			check(data, end, 5);
			if (data.get(end) != 0) throw invalid("EHP-Name");
			int length = data.getInt(end + 1);
			check(data, at, length);
			byte[] raw = new byte[end - name];
			for (int k = 0; k < raw.length; k++) raw[k] = data.get(name + k);
			// Separate calls: on Android, Buffer.position() and limit() return Buffer, not ByteBuffer.
			ByteBuffer view = data.duplicate();
			view.position(at);
			view.limit(at + length);
			ByteBuffer content = view.slice().order(ByteOrder.LITTLE_ENDIAN);
			if (result.put(new String(raw, StandardCharsets.US_ASCII), content) != null) throw invalid("EHP-Duplikat");
		}
		return result;
	}

	/** One file of a whole EHP archive (e.g. dmy_card00.gim of cardalbum.ehp). Throws IllegalArgumentException. */
	static byte[] ehpMember(byte[] archive, String name) {
		if (archive == null) throw invalid("EHP");
		ByteBuffer file = member(archive(archive, 0, archive.length, 4096), name);
		byte[] bytes = new byte[file.remaining()];
		file.duplicate().get(bytes);
		return bytes;
	}

	private static ByteBuffer member(Map<String, ByteBuffer> files, String name) {
		ByteBuffer file = files.get(name);
		if (file == null) throw invalid(name);
		return file;
	}

	/** recipe_name and chr_name: u32 count, u32 table offset, u32 text start, count × u32 offsets. */
	private static String[] strings(ByteBuffer data) {
		check(data, 0, 12);
		int count = data.getInt(0), table = data.getInt(4), start = data.getInt(8);
		if (count < 1 || count > 4096) throw invalid("Namenstabelle");
		check(data, table, count * 4);
		String[] result = new String[count];
		for (int i = 0; i < count; i++) result[i] = utf16(data, start, data.getInt(table + i * 4));
		return result;
	}

	/** pack_name_str: u32 text start (= 4 × (count + 1)), count × u32 offsets. */
	private static String[] packStrings(ByteBuffer data) {
		check(data, 0, 4);
		int start = data.getInt(0);
		if (start < 8 || start % 4 != 0 || start > data.limit()) throw invalid("Boosternamen");
		int count = start / 4 - 1;
		String[] result = new String[count];
		for (int i = 0; i < count; i++) result[i] = utf16(data, start, data.getInt(4 + i * 4));
		return result;
	}

	private static String utf16(ByteBuffer data, int start, int offset) {
		if (offset < 0 || start < 0) throw invalid("Namensverweis");
		int at = start + offset;
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < 256; i++) {
			if (at + 2 * i == data.limit()) return text.toString(); // the last name may end with the file
			check(data, at + 2 * i, 2);
			char c = data.getChar(at + 2 * i);
			if (c == 0) return text.toString();
			text.append(c);
		}
		throw invalid("Namenslänge");
	}

	private static String ascii(ByteBuffer b, int at) {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < 32 && at >= 0 && at + i < b.limit(); i++) {
			int c = b.get(at + i) & 0xFF;
			if (c == 0) break;
			if (c < 0x20 || c > 0x7E) return "";
			text.append((char)c);
		}
		return text.toString();
	}

	private static ByteBuffer le(byte[] bytes) { return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN); }

	private static void check(ByteBuffer data, int start, int length) {
		if (start < 0 || length < 0 || start > data.limit() || length > data.limit() - start) throw invalid("Lesebereich");
	}

	private static IllegalArgumentException invalid(String field) {
		return new IllegalArgumentException("Ungültige Deckdaten: " + field);
	}
}
