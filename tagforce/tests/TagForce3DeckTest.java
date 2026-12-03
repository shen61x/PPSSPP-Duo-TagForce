package org.ppsspp.ppsspp.duo.games.tagforce;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Data.Language;

/**
 * Deck database: synthetic save blocks always; with a folder of the local disc files (BOOT.BIN, the five
 * cardinfo_<eng/ger/fra/ita/spa>.ehp) also the real recipes, owners, names and boosters in every language,
 * and with RAM dumps of separate test states the current deck of the loaded save.
 */
public final class TagForce3DeckTest {
	private static int checks;

	public static void main(String[] args) throws IOException {
		ownDecks();
		search();
		plans();
		takeover();
		places();
		if (args.length >= 1 && Files.isReadable(Path.of(args[0], "BOOT.BIN"))) {
			byte[] boot = Files.readAllBytes(Path.of(args[0], "BOOT.BIN"));
			TagForce3Decks.Database database = TagForce3Decks.parse(boot);
			recipes(database);
			names(database);
			languages(database);
			packs(database);
			malformed(boot);
			fuzz(boot);
			for (Language language : Language.values()) {
				Path archive = Path.of(args[0], language.archive);
				if (!Files.isReadable(archive)) continue;
				TagForce3Data.Catalog catalog = new TagForce3Data.Catalog(Files.readAllBytes(archive), language);
				if (language == Language.DE) cards(database, catalog);
				index(database, catalog, language);
			}
			Path album = Path.of(args[0], "cardalbum.ehp");
			if (Files.isReadable(album)) {
				byte[] back = TagForce3Decks.ehpMember(Files.readAllBytes(album), "dmy_card00.gim");
				check(back.length == 5328 && back[0] == 'M' && back[1] == 'I' && back[2] == 'G', "Kartenrückseite dmy_card00.gim (GIM)");
				failure(() -> TagForce3Decks.ehpMember(new byte[16], "dmy_card00.gim"), "Kein EHP-Archiv");
			}
			for (int i = 1; i < args.length; i++) dump(Path.of(args[i]), database);
		}
		System.out.println(checks + " Deck-Prüfungen bestanden");
	}

	private static void recipes(TagForce3Decks.Database database) {
		check(database.recipes.length == 462, "462 Rezepte");
		int main = 0, extra = 0, side = 0, destiny = 0;
		for (TagForce3Decks.Deck deck : database.recipes) {
			main += deck.main.length;
			extra += deck.extra.length;
			side += deck.side.length;
			if (deck.destiny.length > 0) destiny++;
			check(deck.main.length >= 40 && deck.main.length <= 60 && deck.extra.length <= 15 && deck.side.length <= 15,
				"Deckgrößen im Rahmen der Spielregeln");
			Set<Integer> all = new HashSet<>();
			for (int id : deck.all()) all.add(id);
			for (int id : deck.destiny) check(all.contains(id), "Destiny-Karte im eigenen Rezept");
		}
		check(main == 19029 && extra == 875 && side == 65, "Kartensummen wie im Python-Abgleich");
		check(destiny == 298, "298 Rezepte mit Destiny-Karten");
		TagForce3Decks.Deck start = database.recipes[0];
		check(start.owner == 1 && start.main.length == 40 && start.extra.length == 0 && start.side.length == 15,
			"RCP000: Startdeck des Spielers, 40 + 15 Side");
		check(start.main[0] == 4774 && start.side[0] == 5243, "RCP000: erste Karten");
		check(Arrays.equals(database.recipesOf(2), new int[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10}), "Jaden: Rezepte 1 bis 10");
		check(database.recipes[1].extra.length == 15 && database.recipes[1].extra[0] == 7806, "Jaden 01: Extradeck");
		check(database.recipesOf(126).length == 3 && database.recipesOf(127).length == 0, "Besitzer 126, kein 127");
		check("disc0:/PSP_GAME/USRDIR/field/faceicon/mini_bup_judai_0.gim".equals(database.portraitPath(2)), "Porträt Jaden");
		int faces = 0;
		for (int row = 0; row < database.owners.length; row += 3) if (database.portraitPath(database.owners[row]) != null) faces++;
		check(faces == 43, "43 Porträts aus der ISO-Liste");
		check(database.portraitPath(1) == null, "Kein Porträt für das Startdeck");
	}

	private static void names(TagForce3Decks.Database database) {
		check(database.deckName(Language.DE, database.recipes[1]).equals("Jaden Yuki 01"), "Rezeptname");
		check(database.deckName(Language.DE, database.recipes[461]).equals("Sironos 03"), "Letzter Rezeptname");
		check(database.ownerName(Language.DE, 2).equals("Jaden Yuki"), "Charakter 2");
		check(database.ownerName(Language.EN, 3).equals("Syrus Truesdale"), "Charakter 3 englisch");
		// Story characters 2..141 (friendship records, "Freundschaft aller"): every one has a name.
		for (int id = TagForce3Save.FIRST_CHARACTER; id < TagForce3Save.FIRST_CHARACTER + TagForce3Save.CHARACTERS; id++) {
			check(!database.ownerName(Language.DE, id).isEmpty() && !database.ownerName(Language.EN, id).isEmpty(), "Name für jeden Charakter");
		}
		check(database.ownerName(Language.DE, 2).equals("Jaden Yuki") && database.ownerName(Language.DE, 5).equals("Zane Truesdale"),
			"Charakter 2 und 5");
		for (int row = 0; row < database.owners.length; row += 3) {
			check(!database.ownerName(Language.DE, database.owners[row]).isEmpty(), "Jeder Besitzer hat einen Namen");
		}
	}

	/** Recipe, character and booster names exist in all five languages and differ where the game translates them. */
	private static void languages(TagForce3Decks.Database database) {
		for (Language language : Language.values()) {
			for (TagForce3Decks.Deck deck : database.recipes) check(!database.deckName(language, deck).isBlank(), language + ": Rezeptname");
			for (int row = 0; row < database.owners.length; row += 3) {
				check(!database.ownerName(language, database.owners[row]).isBlank(), language + ": Besitzername");
			}
			for (TagForce3Decks.Pack pack : database.packs) check(!database.packName(language, pack).isBlank(), language + ": Boostername");
		}
		check(database.packName(Language.FR, database.packs[0]).equals("Apprenti Dompteur")
			&& database.packName(Language.IT, database.packs[0]).equals("Primi Mostri")
			&& database.packName(Language.ES, database.packs[0]).equals("Monstruos para Principiante"), "Boostername FR/IT/ES");
		check(database.ownerName(Language.IT, 3).equals("Syrus Truesdale"), "Charakter 3 italienisch (wie im Laborduell)");
		check(TagForce3Decks.fold("Cœur Élémentaire").equals("coeur elementaire") && TagForce3Decks.fold("Dragón").equals("dragon")
			&& TagForce3Decks.fold("Città").equals("citta"), "Suche ohne Akzente (œ, é, ó, à)");
	}

	private static void packs(TagForce3Decks.Database database) {
		check(database.packs.length == 41, "41 Booster mit fester Liste");
		check(database.packs[0].index == 0 && database.packs[0].cards.length == 68, "Anfänger-Monster: 68 Karten");
		check(database.packName(Language.DE, database.packs[0]).equals("Anfänger-Monster"), "Boostername deutsch");
		check(database.packName(Language.EN, database.packs[0]).equals("Beginner Monsters"), "Boostername englisch");
		for (TagForce3Decks.Pack pack : database.packs) check(pack.index != 34, "Sammelpack ausgeschlossen");
		int[] packs = database.packsFor(database.packs[0].cards[0]);
		check(packs.length >= 1 && packs[0] == 0, "Booster zu einer Karte");
		check(database.packsFor(1).length == 0, "Keine Booster für unbekannte Karte");
	}

	private static void cards(TagForce3Decks.Database database, TagForce3Data.Catalog catalog) {
		Set<Integer> distinct = new HashSet<>();
		for (TagForce3Decks.Deck deck : database.recipes) {
			for (int id : deck.all()) {
				check(catalog.hasCard(id), "Rezeptkarte im deutschen Katalog");
				distinct.add(id);
			}
			for (int id : deck.extra) {
				TagForce3Data.Brief card = catalog.brief(id);
				check(card.category == 1 && (card.fusion() || card.synchro()), "Extradeck nur Fusion und Synchro");
			}
		}
		check(distinct.size() == 2048, "2.048 verschiedene Karten in Rezepten");
		for (TagForce3Decks.Pack pack : database.packs) {
			for (int id : pack.cards) check(catalog.hasCard(id), "Boosterkarte im Katalog");
		}
	}

	private static void index(TagForce3Decks.Database database, TagForce3Data.Catalog catalog, Language language) {
		long start = System.nanoTime();
		TagForce3Decks.Index index = TagForce3Decks.index(database, catalog);
		long ms = (System.nanoTime() - start) / 1_000_000;
		Map<String, Integer> series = new HashMap<>();
		int fusion = 0, synchro = 0, ritual = 0, typed = 0;
		for (int r = 0; r < index.summaries.length; r++) {
			TagForce3Decks.Summary summary = index.summaries[r];
			TagForce3Decks.Deck deck = database.recipes[r];
			check(summary.monsters + summary.spells + summary.traps == deck.main.length, "Kartenarten ergeben das Hauptdeck");
			check(summary.cover != 0, "Titelkarte");
			if (!summary.series.isEmpty()) series.merge(summary.series, 1, Integer::sum);
			if (summary.extraFusion > 0) fusion++;
			if (summary.extraSynchro > 0) synchro++;
			if (summary.rituals > 0) ritual++;
			if (summary.race != 0) typed++;
		}
		check(index.names.size() == 2048, "Suchnamen aller Rezeptkarten");
		if (language == Language.DE) {
			check(index.summaries[1].series.equals("Elementarheld"), "Jaden 01: Serie Elementarheld");
			check(index.summaries[0].race == 15, "Startdeck: überwiegend Krieger");
		}
		System.out.println(language + ": Index in " + ms + " ms, Fusion " + fusion + ", Synchro " + synchro + ", Ritual " + ritual
			+ ", mit Monstertyp " + typed + ", Serien " + series);
	}

	private static void malformed(byte[] boot) {
		failure(() -> TagForce3Decks.parse(Arrays.copyOf(boot, 0x100000)), "Abgeschnittenes BOOT.BIN");
		byte[] header = boot.clone();
		header[TagForce3Decks.RECIPE_ARCHIVE] = 0;
		failure(() -> TagForce3Decks.parse(header), "Zerstörter EHP-Kopf");
		byte[] owner = boot.clone();
		ByteBuffer.wrap(owner).order(ByteOrder.LITTLE_ENDIAN).putInt(TagForce3Decks.OWNERS + 16 + 4, 5);
		failure(() -> TagForce3Decks.parse(owner), "Überlappende Rezeptbesitzer");
		byte[] count = boot.clone();
		ByteBuffer.wrap(count).order(ByteOrder.LITTLE_ENDIAN).putInt(TagForce3Decks.OWNERS + 8, 0);
		failure(() -> TagForce3Decks.parse(count), "Besitzer ohne Rezepte");
		failure(() -> TagForce3Decks.parse(null), "Kein BOOT.BIN");
	}

	/** Random damage in the recipe, owner, route and pack tables and in save blocks: parse or IllegalArgumentException. */
	private static void fuzz(byte[] boot) {
		java.util.Random random = new java.util.Random(30);
		int[][] regions = {{TagForce3Decks.RECIPE_ARCHIVE, TagForce3Decks.RECIPE_ARCHIVE_SIZE},
			{TagForce3Decks.CHARACTER_NAMES, TagForce3Decks.CHARACTER_NAMES_SIZE}, {TagForce3Decks.PACK_NAMES, TagForce3Decks.PACK_NAMES_SIZE},
			{TagForce3Decks.OWNERS, TagForce3Decks.OWNER_ROWS * TagForce3Decks.OWNER_ROW},
			{TagForce3Decks.ROUTES, TagForce3Decks.ROUTE_ROWS * TagForce3Decks.ROUTE_ROW},
			{TagForce3Decks.PACKS, TagForce3Decks.PACK_ROWS * TagForce3Decks.PACK_ROW}, {TagForce3Decks.DESTINY, TagForce3Decks.RECIPES * 8}};
		int parsed = 0, rejected = 0;
		for (int round = 0; round < 1500; round++) {
			byte[] copy = boot.clone();
			int[] region = regions[round % regions.length];
			int edits = 1 + random.nextInt(8);
			for (int e = 0; e < edits; e++) {
				int at = region[0] + (round % 3 == 0 ? random.nextInt(Math.min(region[1], 64)) : random.nextInt(region[1]));
				copy[at] = (byte)(random.nextBoolean() ? random.nextInt(256) : copy[at] ^ (1 << random.nextInt(8)));
			}
			try {
				TagForce3Decks.Database database = TagForce3Decks.parse(copy);
				for (TagForce3Decks.Deck deck : database.recipes) database.deckName(Language.DE, deck);
				database.packsFor(4774);
				parsed++;
			} catch (IllegalArgumentException expected) {
				rejected++;
			}
		}
		for (int round = 0; round < 3000; round++) {
			byte[] block = new byte[TagForce3Decks.OWN_READ_SIZE];
			random.nextBytes(block);
			if (round % 2 == 0) java.util.Arrays.fill(block, 0, block.length / 2, (byte)0);
			for (TagForce3Decks.Deck deck : TagForce3Decks.ownDecks(block, "?")) {
				check(deck.main.length <= 60 && deck.extra.length <= 15 && deck.side.length <= 15 && deck.ownName.length() <= 32,
					"Zufälliger Spielstandblock bleibt in den Grenzen");
			}
		}
		check(parsed + rejected == 1500, "Fuzzer ohne unerwartete Ausnahme");
		System.out.println("Deck-Fuzzer: " + parsed + " gelesen, " + rejected + " abgelehnt, 3000 Spielstandblöcke");
	}

	private static void ownDecks() {
		byte[] block = new byte[TagForce3Decks.OWN_READ_SIZE];
		ByteBuffer b = ByteBuffer.wrap(block).order(ByteOrder.LITTLE_ENDIAN);
		check(TagForce3Decks.ownDecks(block, "Aktuell").isEmpty(), "Leerer Spielstand: keine Decks");
		int current = TagForce3Decks.CURRENT_BLOCK - TagForce3Decks.OWN_READ;
		b.putInt(current, 40).putInt(current + 4, 2).putInt(current + 8, 1);
		for (int i = 0; i < 40; i++) b.putShort(current + TagForce3Decks.BLOCK_MAIN + 2 * i, (short)(4000 + i));
		b.putShort(current + TagForce3Decks.BLOCK_SIDE, (short)4100).putShort(current + TagForce3Decks.BLOCK_SIDE + 2, (short)4101);
		b.putShort(current + TagForce3Decks.BLOCK_EXTRA, (short)4200);
		int slot = TagForce3Decks.OWN_FIRST - TagForce3Decks.OWN_READ + 3 * TagForce3Decks.OWN_STRIDE;
		b.putInt(slot, 1);
		String name = "Mein Deck";
		for (int i = 0; i < name.length(); i++) b.putChar(slot + TagForce3Decks.OWN_NAME + 2 * i, name.charAt(i));
		b.putInt(slot + TagForce3Decks.OWN_BLOCK, 41);
		int broken = TagForce3Decks.OWN_FIRST - TagForce3Decks.OWN_READ + 7 * TagForce3Decks.OWN_STRIDE;
		b.putInt(broken, 1).putInt(broken + TagForce3Decks.OWN_BLOCK, 61);
		List<TagForce3Decks.Deck> decks = TagForce3Decks.ownDecks(block, "Aktuell");
		check(decks.size() == 2, "Aktuelles Deck und ein gültiger Platz");
		TagForce3Decks.Deck first = decks.get(0), second = decks.get(1);
		check(first.key == TagForce3Decks.CURRENT_KEY && first.ownName.equals("Aktuell"), "Name fällt auf den Standard zurück");
		check(first.main.length == 40 && first.main[39] == 4039 && Arrays.equals(first.side, new int[] {4100, 4101})
			&& Arrays.equals(first.extra, new int[] {4200}), "Deckblock: Haupt-, Side- und Extradeck");
		check(second.key == TagForce3Decks.OWN_KEY + 3 && second.ownName.equals("Mein Deck") && second.main.length == 41,
			"Benutzerrezept auf Platz 4");
		failure(() -> TagForce3Decks.ownDecks(new byte[10], ""), "Falsche Blockgröße");
		failure(() -> TagForce3Decks.ownDecks(null, ""), "Kein Block");
		byte[] records = new byte[12];
		records[5] = 3;
		check(TagForce3Decks.copies(records, new int[] {10, 20, 30}, 20) == 3, "Exemplare im Kartenbestand");
		check(TagForce3Decks.copies(records, new int[] {10, 20, 30}, 25) == -1, "Unbekannte Karte im Bestand");
		check(TagForce3Decks.copies(null, new int[] {10}, 10) == -1, "Bestand noch nicht gelesen");
	}

	private static void search() {
		check(TagForce3Decks.fold("Elementarheld Größe").equals("elementarheld grose"), "Suche ohne Umlaute");
		check(TagForce3Decks.firstWord("Cyber-Drache").equals("Cyber") && TagForce3Decks.firstWord("").isEmpty(), "Erstes Wort");
		int[][] counted = TagForce3Decks.counted(new int[] {5, 6, 5, 5});
		check(counted.length == 2 && counted[0][0] == 5 && counted[0][1] == 3 && counted[1][1] == 1, "Exemplare je Karte");
	}

	// --- Deck takeover (0.3.2): plan, cards, bytes ---

	private static final int[] IDS = new int[TagForce3Save.CARD_COUNT];
	static {
		for (int i = 0; i < IDS.length; i++) IDS[i] = 4000 + i;
	}

	private static TagForce3Decks.Deck deck(int[] main, int[] extra, int[] side, int[] destiny) {
		return new TagForce3Decks.Deck(7, 2, null, main, extra, side, destiny);
	}

	/** 40 main: 4000 ×3, 4001 ×3, 4002…4035 once; extra 4050 ×2; side 4060; Destiny 4000. */
	private static TagForce3Decks.Deck sample() {
		int[] main = new int[40];
		for (int i = 0; i < 3; i++) main[i] = 4000;
		for (int i = 3; i < 6; i++) main[i] = 4001;
		for (int i = 6; i < 40; i++) main[i] = 4002 + i - 6;
		return deck(main, new int[] {4050, 4050}, new int[] {4060}, new int[] {4000});
	}

	private static byte[] records() {
		byte[] records = new byte[IDS.length * 4];
		for (int i = 0; i < IDS.length; i++) {
			records[4 * i] = 0x04;
			records[4 * i + 2] = 3;
			records[4 * i + 3] = (byte)(0x40 + i);
		}
		records[1] = 1;
		records[4 + 1] = 3;
		records[2 * 4 + 1] = (byte)(0x80 | 2);
		records[3 * 4] = 0;
		records[50 * 4 + 1] = 1;
		records[70 * 4 + 1] = 5;
		return records;
	}

	private static void plans() {
		Map<Integer, Integer> none = Map.of();
		byte[] records = records();
		TagForce3Decks.Plan plan = TagForce3Decks.plan(sample(), records, IDS, none);
		check(plan.problem == TagForce3Decks.Problem.NONE && plan.allowed(), "Gültiges Deck");
		check(plan.needed.get(4000) == 3 && plan.needed.get(4050) == 2 && plan.needed.get(4060) == 1 && plan.needed.size() == 38,
			"Benötigte Exemplare über Haupt-, Extra- und Sidedeck");
		check(plan.owned == 6 && plan.lacking == 37 && plan.owned + plan.lacking == sample().size(), "Vorhanden und fehlend zusammen = Deckgröße");
		check(plan.missing.get(4000) == 2 && !plan.missing.containsKey(4001) && plan.missing.get(4050) == 1 && plan.missing.get(4060) == 1
			&& !plan.missing.containsKey(4002) && plan.missing.size() == 36, "Fehlende Anzahl je Karte");

		byte[] limited = records.clone();
		limited[4 + 2] = 1;
		TagForce3Decks.Plan banned = TagForce3Decks.plan(sample(), limited, IDS, Map.of(4001, 1));
		check(banned.banned.equals(List.of(4001)) && !banned.allowed(), "Bannliste: drei Exemplare einer limitierten Karte gesperrt");
		limited[4 + 2] = 3;
		check(TagForce3Decks.plan(sample(), limited, IDS, Map.of(4001, 1)).allowed(), "Aufgehobene Bannliste (3 erlaubt) gibt das Deck frei");
		limited[4 + 2] = 0;
		check(TagForce3Decks.plan(sample(), limited, IDS, Map.of(4001, 0)).banned.contains(4001), "Verbotene Karte gesperrt");
		byte[] closed = records.clone();
		closed[5 * 4 + 2] = 0;
		TagForce3Decks.Plan unavailable = TagForce3Decks.plan(sample(), closed, IDS, none);
		check(unavailable.unavailable.equals(List.of(4005)) && !unavailable.allowed(), "Nicht sammelbare Karte gesperrt");

		int[] short39 = Arrays.copyOf(sample().main, 39), long61 = new int[61];
		for (int i = 0; i < 61; i++) long61[i] = 4010 + i % 20;
		check(TagForce3Decks.plan(deck(short39, new int[0], new int[0], new int[0]), records, IDS, none).problem == TagForce3Decks.Problem.SIZE,
			"Hauptdeck unter 40");
		check(TagForce3Decks.plan(deck(long61, new int[0], new int[0], new int[0]), records, IDS, none).problem == TagForce3Decks.Problem.SIZE,
			"Hauptdeck über 60");
		check(TagForce3Decks.plan(deck(sample().main, new int[16], new int[0], new int[0]), records, IDS, none).problem == TagForce3Decks.Problem.SIZE,
			"Extradeck über 15");
		check(TagForce3Decks.plan(deck(sample().main, new int[0], new int[16], new int[0]), records, IDS, none).problem == TagForce3Decks.Problem.SIZE,
			"Sidedeck über 15");
		int[] unknown = sample().main.clone();
		unknown[39] = 9999;
		check(TagForce3Decks.plan(deck(unknown, new int[0], new int[0], new int[0]), records, IDS, none).problem == TagForce3Decks.Problem.UNKNOWN_CARD,
			"Unbekannte Karte");
		int[] four = sample().main.clone();
		four[39] = 4000;
		check(TagForce3Decks.plan(deck(four, new int[0], new int[0], new int[0]), records, IDS, none).problem == TagForce3Decks.Problem.COPIES,
			"Vier Exemplare");
		check(TagForce3Decks.plan(deck(sample().main, new int[0], new int[0], new int[] {4090}), records, IDS, none).problem
			== TagForce3Decks.Problem.DESTINY, "Destiny-Karte außerhalb des Decks");
		failure(() -> TagForce3Decks.plan(sample(), new byte[10], IDS, none), "Kartenbestand falscher Größe");
		failure(() -> TagForce3Decks.plan(null, records, IDS, none), "Kein Deck");

		// Adding: only the deck's cards, only up to what it needs; flags, high bit and other bytes stay.
		byte[] after = TagForce3Save.ensure(records, IDS, none, plan.needed);
		check(TagForce3Save.added(records, after) == plan.lacking, "Genau die fehlenden Exemplare ergänzt");
		check(TagForce3Decks.plan(sample(), after, IDS, none).complete(), "Danach ist das Deck vollständig");
		for (int i = 0; i < IDS.length; i++) {
			int need = plan.needed.getOrDefault(IDS[i], 0), had = TagForce3Save.copies(records, i);
			boolean changed = !Arrays.equals(Arrays.copyOfRange(records, 4 * i, 4 * i + 4), Arrays.copyOfRange(after, 4 * i, 4 * i + 4));
			if (need <= had) check(!changed, "Unbeteiligte oder vollständige Karte unverändert (" + IDS[i] + ")");
			else check(TagForce3Save.copies(after, i) == need && after[4 * i + 2] == records[4 * i + 2] && after[4 * i + 3] == records[4 * i + 3],
				"Nur die Exemplarzahl steigt (" + IDS[i] + ")");
		}
		check((after[2 * 4 + 1] & 0x80) != 0 && (after[1] & 0x7F) == 3, "Oberes Bit der Exemplarzahl bleibt");
		check(after[3 * 4] == 0x02 && after[4] == 0x04, "Neue Karte bekommt die Markierung „neu“, vorhandene behält ihre");
		check(TagForce3Save.copies(after, 70) == 5, "Mehr als nötig vorhanden: nichts wird verringert");
		check(Arrays.equals(TagForce3Save.ensure(after, IDS, none, plan.needed), after), "Zweites Ergänzen ändert nichts");
		failure(() -> TagForce3Save.ensure(records, IDS, none, Map.of(9999, 1)), "Unbekannte Karte nicht ergänzt");
		failure(() -> TagForce3Save.ensure(closed, IDS, none, Map.of(4005, 1)), "Nicht sammelbare Karte nicht ergänzt");
		failure(() -> TagForce3Save.ensure(records, IDS, none, Map.of(4000, 4)), "Höchstens drei Exemplare");
		Map<Integer, Integer> single = Map.of(4050, 2);
		byte[] one = TagForce3Save.ensure(records, IDS, none, single);
		check(TagForce3Save.added(records, one) == 1 && TagForce3Save.copies(one, 50) == 2, "Einzelne Karte aus der Detailansicht ergänzen");
	}

	private static void putName(ByteBuffer b, int at, String name) {
		for (int i = 0; i < name.length(); i++) b.putChar(at + 2 * i, name.charAt(i));
	}

	/** OWN_READ bytes with a Start-Deck-like current deck, garbage before its name and in some slots. */
	private static byte[] ownBlock() {
		byte[] own = new byte[TagForce3Decks.OWN_READ_SIZE];
		for (int i = 0; i < own.length; i += 7) own[i] = (byte)(i * 31);
		ByteBuffer b = ByteBuffer.wrap(own).order(ByteOrder.LITTLE_ENDIAN);
		for (int slot = 0; slot < TagForce3Decks.OWN_SLOTS; slot++) b.putInt(TagForce3Decks.OWN_FIRST - TagForce3Decks.OWN_READ + slot * TagForce3Decks.OWN_STRIDE, 0);
		int name = TagForce3Decks.CURRENT_NAME - TagForce3Decks.OWN_READ, block = TagForce3Decks.CURRENT_BLOCK - TagForce3Decks.OWN_READ;
		Arrays.fill(own, name, name + 64, (byte)0);
		putName(b, name, "Start Deck");
		b.putChar(name + 40, 'x');
		b.putInt(block, 40).putInt(block + 4, 15).putInt(block + 8, 0);
		for (int i = 0; i < 40; i++) b.putShort(block + TagForce3Decks.BLOCK_MAIN + 2 * i, (short)(4040 + i % 20));
		for (int i = 0; i < 15; i++) b.putShort(block + TagForce3Decks.BLOCK_SIDE + 2 * i, (short)(4080 + i));
		b.putInt(block + TagForce3Decks.BLOCK_SIZE, 3);
		for (int i = 0; i < 3; i++) b.putShort(block + TagForce3Decks.BLOCK_SIZE + 4 + 2 * i, (short)(4040 + i));
		return own;
	}

	private static int slotAt(int slot) { return TagForce3Decks.OWN_FIRST - TagForce3Decks.OWN_READ + slot * TagForce3Decks.OWN_STRIDE; }

	private static void takeover() {
		check(TagForce3Decks.OWN_BLOCK + TagForce3Decks.BLOCK_SIZE + 96 == TagForce3Decks.OWN_STRIDE
			&& TagForce3Decks.OWN_DATE + 16 == TagForce3Decks.OWN_BLOCK, "Rezeptplatz: Name, Datum, Deckblock, Destiny-Liste = 372 Bytes");
		check(TagForce3Decks.OWN_READ_SIZE <= 64 * 1024, "Rezeptplätze und aktuelles Deck in einem Schreibvorgang (höchstens 64 KB)");
		byte[] own = ownBlock();
		TagForce3Decks.Backup free = TagForce3Decks.backupSlot(own);
		check(free.slot == 0 && !free.existing, "Erster freier Rezeptplatz");
		ByteBuffer b = ByteBuffer.wrap(own).order(ByteOrder.LITTLE_ENDIAN);
		b.putInt(slotAt(0), 1).putInt(slotAt(1), 1);
		check(TagForce3Decks.backupSlot(own).slot == 2, "Belegte Plätze werden übersprungen");

		String longName = "Ein sehr langer Deckname mit mehr als einunddreißig Zeichen";
		int[] time = {2026, 12, 2, 12, 0, 5};
		byte[] after = TagForce3Decks.takeover(own, sample(), longName, TagForce3Decks.backupSlot(own), time);
		ByteBuffer a = ByteBuffer.wrap(after).order(ByteOrder.LITTLE_ENDIAN);
		int slot = slotAt(2), record = TagForce3Decks.CURRENT_RECORD - TagForce3Decks.OWN_READ;
		check(a.getInt(slot) == 1, "Sicherung belegt den Platz");
		check(Arrays.equals(Arrays.copyOfRange(after, slot + TagForce3Decks.OWN_NAME, slot + TagForce3Decks.OWN_NAME + 64),
			Arrays.copyOfRange(own, record, record + 64)), "Sicherung: Name wie im aktuellen Deck (64 Bytes)");
		check(Arrays.equals(Arrays.copyOfRange(after, slot + TagForce3Decks.OWN_BLOCK, slot + TagForce3Decks.OWN_STRIDE),
			Arrays.copyOfRange(own, record + 64, record + TagForce3Decks.CURRENT_RECORD_SIZE)), "Sicherung: Deckblock und Destiny-Liste unverändert");
		check(a.getShort(slot + TagForce3Decks.OWN_DATE) == 2026 && a.getShort(slot + TagForce3Decks.OWN_DATE + 2) == 12
			&& a.getShort(slot + TagForce3Decks.OWN_DATE + 10) == 5 && a.getInt(slot + TagForce3Decks.OWN_DATE + 12) == 0, "Sicherung: Datum wie das Spiel");
		check(Arrays.equals(Arrays.copyOfRange(after, record, record + TagForce3Decks.CURRENT_RECORD_SIZE),
			TagForce3Decks.currentDeck(longName, sample())), "Aktuelles Deck ersetzt");
		for (int i = 0; i < own.length; i++) {
			boolean inSlot = i >= slot && i < slot + TagForce3Decks.OWN_STRIDE, inRecord = i >= record && i < record + TagForce3Decks.CURRENT_RECORD_SIZE;
			if (!inSlot && !inRecord && own[i] != after[i]) throw new AssertionError("Byte " + i + " außerhalb geändert");
		}
		checks++;
		List<TagForce3Decks.Deck> decks = TagForce3Decks.ownDecks(after, "?");
		TagForce3Decks.Deck current = decks.get(0);
		check(current.key == TagForce3Decks.CURRENT_KEY && current.ownName.equals(longName.substring(0, 31).trim())
			&& Arrays.equals(current.main, sample().main) && Arrays.equals(current.extra, sample().extra)
			&& Arrays.equals(current.side, sample().side) && Arrays.equals(current.destiny, sample().destiny),
			"Gelesenes aktuelles Deck = übernommenes Rezept (Name auf 31 Zeichen gekürzt)");
		TagForce3Decks.Deck saved = null;
		for (TagForce3Decks.Deck deck : decks) if (deck.key == TagForce3Decks.OWN_KEY + 2) saved = deck;
		check(saved != null && saved.ownName.equals("Start Deck") && saved.main.length == 40 && saved.side.length == 15
			&& saved.destiny.length == 3, "Gesichertes altes Deck als Benutzerrezept lesbar");
		check(TagForce3Decks.backupSlot(after).slot == 3, "Nach der Übernahme ist der nächste Platz frei");
		byte[] again = TagForce3Decks.takeover(after, sample(), "Zurück", TagForce3Decks.backupSlot(after), time);
		boolean first = false;
		for (TagForce3Decks.Deck deck : TagForce3Decks.ownDecks(again, "?")) {
			first |= deck.key == TagForce3Decks.OWN_KEY + 3 && Arrays.equals(deck.main, sample().main) && Arrays.equals(deck.destiny, sample().destiny);
		}
		check(first, "Zweite Übernahme sichert das erste Rezept in Platz 4");

		byte[] same = own.clone();
		System.arraycopy(own, record, same, slotAt(5) + TagForce3Decks.OWN_NAME, 64);
		System.arraycopy(own, record + 64, same, slotAt(5) + TagForce3Decks.OWN_BLOCK, TagForce3Decks.BLOCK_SIZE + 96);
		ByteBuffer.wrap(same).order(ByteOrder.LITTLE_ENDIAN).putInt(slotAt(5), 1);
		TagForce3Decks.Backup existing = TagForce3Decks.backupSlot(same);
		check(existing.slot == 5 && existing.existing, "Schon gesichertes Deck wird erkannt");
		byte[] noCopy = TagForce3Decks.takeover(same, sample(), "Neu", existing, time);
		check(Arrays.equals(Arrays.copyOfRange(noCopy, 0, record), Arrays.copyOfRange(same, 0, record)), "Keine zweite Sicherung desselben Decks");

		byte[] full = ownBlock();
		for (int i = 0; i < TagForce3Decks.OWN_SLOTS; i++) ByteBuffer.wrap(full).order(ByteOrder.LITTLE_ENDIAN).putInt(slotAt(i), 1);
		TagForce3Decks.Backup none = TagForce3Decks.backupSlot(full);
		check(none.slot == -1 && !none.existing, "Volle Rezeptplätze: keine Sicherung möglich");
		byte[] unsaved = TagForce3Decks.takeover(full, sample(), "Neu", none, time);
		check(Arrays.equals(Arrays.copyOfRange(unsaved, 0, record), Arrays.copyOfRange(full, 0, record)), "Ohne Sicherung bleiben alle Plätze unverändert");

		failure(() -> TagForce3Decks.takeover(own, sample(), "x", new TagForce3Decks.Backup(0, false), time), "Belegter Platz wird nicht überschrieben");
		failure(() -> TagForce3Decks.takeover(ownBlock(), sample(), "x", new TagForce3Decks.Backup(50, false), time), "Platz außerhalb");
		failure(() -> TagForce3Decks.takeover(ownBlock(), sample(), "x", TagForce3Decks.backupSlot(ownBlock()), new int[] {2026, 13, 1, 0, 0, 0}), "Ungültiges Datum");
		byte[] damaged = ownBlock();
		ByteBuffer.wrap(damaged).order(ByteOrder.LITTLE_ENDIAN).putInt(TagForce3Decks.CURRENT_BLOCK - TagForce3Decks.OWN_READ, 61);
		failure(() -> TagForce3Decks.current(damaged), "Beschädigtes aktuelles Deck erkannt");
		failure(() -> TagForce3Decks.takeover(damaged, sample(), "x", TagForce3Decks.backupSlot(damaged), time), "Keine Übernahme über beschädigte Daten");
		failure(() -> TagForce3Decks.takeover(new byte[100], sample(), "x", null, time), "Falsche Blockgröße");
		failure(() -> TagForce3Decks.currentDeck("x", deck(Arrays.copyOf(sample().main, 39), new int[0], new int[0], new int[0])), "Kein Deck unter 40 Karten");
		failure(() -> TagForce3Decks.currentDeck("x", deck(sample().main, new int[0], new int[0], new int[47])), "Destiny-Liste über 46");
		byte[] control = TagForce3Decks.currentDeck("A\u0001B", sample());
		check(control[2] == ' ' && control[4] == 'B', "Steuerzeichen im Namen werden zu Leerzeichen");
	}

	/** The places a takeover may write are exactly the lab-proven modules, read by their own watches. */
	private static void places() {
		int n = TagForce3Profile.MODULES.length;
		check(n <= 16 && TagForce3Profile.OFFSETS.length == n && TagForce3Profile.SIZES.length == n
			&& TagForce3Profile.INDEX_OFFSETS.length == n && TagForce3Profile.INDEX_SCALES.length == n, "Höchstens 16 gleich lange Watch-Tabellen");
		check(TagForce3Profile.PLACE_COUNT == 2 && TagForce3Profile.PLACE_WATCHES + TagForce3Profile.PLACE_COUNT == n, "Ort-Watches am Ende");
		check(TagForce3Profile.MODULES[TagForce3Profile.PLACE_WATCHES].equals("modfield")
			&& TagForce3Profile.MODULES[TagForce3Profile.PLACE_WATCHES + 1].equals("modtitle"), "Nur Spielfeld und Hauptmenü");
		for (String module : TagForce3Profile.MODULES) check(!module.equals("moddeck") && !module.equals("modrecipe_viewer"), "Kein Editor als Schreibort");
	}

	/**
	 * Current deck in the save of a separate test state. When it is one of the disc's recipes (a lab
	 * takeover, 2 December 2026), today's writer must produce exactly the bytes the game kept after
	 * saving and loading again, or (after the deck editor) the same cards in the game's order.
	 */
	private static void dump(Path ram, TagForce3Decks.Database database) throws IOException {
		byte[] bytes = Files.readAllBytes(ram);
		ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
		int base = 0x08804000 - 0x08000000;
		int save = base + TagForce3Save.BASE + 4 * b.getInt(base + TagForce3Save.INDEX);
		if (b.getInt(save) != TagForce3Save.HEADER_VALUE) {
			System.out.println(ram.getFileName() + ": kein Spielstand geladen");
			return;
		}
		byte[] block = Arrays.copyOfRange(bytes, save + TagForce3Decks.OWN_READ, save + TagForce3Decks.OWN_READ + TagForce3Decks.OWN_READ_SIZE);
		List<TagForce3Decks.Deck> decks = TagForce3Decks.ownDecks(block, "?");
		check(!decks.isEmpty() && decks.get(0).key == TagForce3Decks.CURRENT_KEY && decks.get(0).main.length >= 40, ram.getFileName() + ": aktuelles Deck");
		for (TagForce3Decks.Deck deck : decks) for (int id : deck.all()) check(id >= 3720 && id < 16384, "Karten-ID im eigenen Deck");
		TagForce3Decks.Deck current = decks.get(0);
		String result = "";
		for (TagForce3Decks.Deck recipe : database.recipes) {
			String name = database.deckName(Language.DE, recipe);
			if (!name.equals(current.ownName) || !sameCards(recipe, current)) continue;
			int at = save + TagForce3Decks.CURRENT_RECORD;
			boolean exact = Arrays.equals(Arrays.copyOfRange(bytes, at, at + TagForce3Decks.CURRENT_RECORD_SIZE), TagForce3Decks.currentDeck(name, recipe));
			check(exact || Arrays.equals(current.main, recipe.main), ram.getFileName() + ": übernommenes Rezept bytegleich oder nur umsortiert");
			result = ", übernommenes Rezept " + recipe.key + (exact ? " bytegleich" : " (gleiche Karten, Reihenfolge des Spiels)");
		}
		System.out.println(ram.getFileName() + ": " + decks.size() + " eigene Decks, aktuell „" + current.ownName + "“ "
			+ current.main.length + "/" + current.extra.length + "/" + current.side.length + result);
	}

	private static boolean sameCards(TagForce3Decks.Deck a, TagForce3Decks.Deck b) {
		return Arrays.equals(sorted(a.main), sorted(b.main)) && Arrays.equals(sorted(a.extra), sorted(b.extra))
			&& Arrays.equals(sorted(a.side), sorted(b.side)) && Arrays.equals(sorted(a.destiny), sorted(b.destiny));
	}

	private static int[] sorted(int[] ids) {
		int[] copy = ids.clone();
		Arrays.sort(copy);
		return copy;
	}

	private static void check(boolean condition, String name) {
		if (!condition) throw new AssertionError(name);
		checks++;
	}

	private static void failure(Runnable action, String name) {
		try {
			action.run();
		} catch (IllegalArgumentException expected) {
			checks++;
			return;
		}
		throw new AssertionError(name);
	}
}
