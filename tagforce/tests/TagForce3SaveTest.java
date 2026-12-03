package org.ppsspp.ppsspp.duo.games.tagforce;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Host checks for the save work area edits. Optional arguments: the folder with the staged disc
 * files (BOOT.BIN, cardinfo_ger.ehp) and RAM dumps of separate test states from the libretro lab.
 */
public final class TagForce3SaveTest {
	private static final int RAM = 0x08000000;
	private static final int MAIN_MODULE = 0x08804000;
	private static int checks;

	public static void main(String[] args) throws IOException {
		view();
		dpMultiplier();
		options();
		cardsSynthetic();
		friendship();
		boosters();
		currentStats();
		duoField();
		if (args.length >= 1) {
			Path disc = Path.of(args[0]);
			byte[] boot = Files.readAllBytes(disc.resolve("BOOT.BIN"));
			TagForce3Profile.checkHash(boot, TagForce3Profile.FINGERPRINTS[3]);
			byte[] shop = Files.readAllBytes(disc.resolve("rel_shop.prx"));
			check(shop.length == TagForce3Profile.FINGERPRINT_LENGTHS[4], "rel_shop.prx Größe");
			TagForce3Profile.checkHash(shop, TagForce3Profile.FINGERPRINTS[4]);
			check(new String(shop, 0x54 + 0x20604, 15, java.nio.charset.StandardCharsets.US_ASCII).equals("shop/all_%c.ehp"), "rel_shop.prx Basisanker");
			byte[] table = Arrays.copyOfRange(boot, TagForce3Save.BANLIST_OFFSET, TagForce3Save.BANLIST_OFFSET + TagForce3Save.BANLIST_SIZE);
			int[] ids = TagForce3Save.checkIds(new TagForce3Data.Catalog(Files.readAllBytes(disc.resolve("cardinfo_ger.ehp"))).ids());
			Map<Integer, Integer> banlist = TagForce3Save.banlist(table, ids);
			check(banlist.size() == 114, "Bannliste mit 114 Einträgen aus BOOT.BIN");
			check(count(banlist, 0) == 43 && count(banlist, 1) == 59 && count(banlist, 2) == 12, "43 verboten, 59 limitiert, 12 halb");
			check(banlist.get(4844) == 0 && banlist.get(4054) == 1, "Topf der Gier verboten, Sangan limitiert");
			byte[] bad = table.clone();
			bad[2] = 1;
			failure(() -> TagForce3Save.banlist(bad, ids), "Veränderte Bannliste");
			for (int i = 1; i < args.length; i++) realDump(Path.of(args[i]), ids, banlist);
		}
		System.out.println(checks + " Spielfunktions-Prüfungen bestanden");
	}

	private static void view() {
		byte[] frame = frame(0x00030000, 9000, 38, 38, new byte[] {0x0a, (byte)0xa8, 0x10});
		TagForce3Save.View view = TagForce3Save.View.of(frame);
		check(view.loaded && view.dp == 38 && view.dpTotal == 38 && view.playTime == 9000, "Spielstandausschnitt");
		check(!TagForce3Save.View.of(frame(0, 9000, 38, 38, new byte[3])).loaded, "Unbekannte Kennung");
		check(!TagForce3Save.View.of(frame(0x00030000, 0, 38, 38, new byte[3])).loaded, "Ohne Spielzeit nicht geladen");
		check(!TagForce3Save.View.of(frame(0x00030000, 9000, -1, 38, new byte[3])).loaded, "Negative DP");
		byte[] unnamed = frame(0x00030000, 9000, 1, 1, new byte[3]);
		unnamed[TagForce3Save.HEADER_SIZE] = 0;
		unnamed[TagForce3Save.HEADER_SIZE + 1] = 0;
		check(!TagForce3Save.View.of(unnamed).loaded, "Ohne Spielername nicht geladen");
		check(TagForce3Save.View.of(new byte[5]) == null && TagForce3Save.View.of(null) == null, "Unvollständiger Ausschnitt");
		// Game language: +0xFE04 bits 0-2 (1 eng, 2 ger, 3 fra, 4 ita, 5 spa), the other bits are options.
		TagForce3Data.Language[] expected = {null, TagForce3Data.Language.EN, TagForce3Data.Language.DE, TagForce3Data.Language.FR,
			TagForce3Data.Language.IT, TagForce3Data.Language.ES, null, null};
		for (int code = 0; code < 8; code++) {
			byte[] options = {(byte)(0x28 | code), (byte)0xa8, 0x10};
			check(TagForce3Save.language(TagForce3Save.View.of(frame(0x00030000, 9000, 38, 38, options))) == expected[code],
				"Spielsprache aus Optionsbits " + code);
			check((TagForce3Save.withOption(options, TagForce3Save.Option.MESSAGE_SPEED, 2)[0] & 7) == code,
				"Optionsänderung behält die Spielsprache " + code);
		}
		check(TagForce3Save.language(null) == null, "Ohne Ausschnitt keine Spielsprache");
		// Before boot the work area is empty: language 0, nothing is switched.
		check(TagForce3Save.language(TagForce3Save.View.of(frame(0, 0, 0, 0, new byte[3]))) == null, "Leerer Arbeitsbereich: unbekannt");
	}

	private static void dpMultiplier() {
		TagForce3Save.DpMultiplier dp = new TagForce3Save.DpMultiplier();
		check(dp.observe(view(1000, 100, 500), 2) == -1, "Erste Beobachtung setzt nur die Basis");
		check(dp.observe(view(1003, 138, 538), 2) == 176, "Duellgewinn verdoppelt");
		dp.wrote(176);
		check(dp.observe(view(1006, 176, 538), 2) == -1, "Eigener Schreibvorgang zählt nicht als Gewinn");
		check(dp.observe(view(1009, 76, 538), 2) == -1, "Kauf wird nicht verändert");
		check(dp.observe(view(1012, 116, 578), 3) == 196, "Faktor drei");
		dp.wrote(196);
		check(dp.observe(view(4000, 296, 678), 2) == -1, "Sprung der Spielzeit: Spielstand geladen");
		check(dp.observe(view(4003, 396, 878), 2) == -1, "Ungleicher Gesamtzuwachs");
		check(dp.observe(view(4006, 496, 978), 1) == -1, "Faktor eins ist aus");
		check(dp.observe(view(4003, 596, 1078), 2) == -1, "Rückwärts laufende Spielzeit");
		check(dp.observe(view(4006, 999_999_000, 999_999_000), 2) == -1, "Unplausibler Riesengewinn");
		check(dp.observe(view(4009, 999_999_900, 999_999_900), 2) == TagForce3Save.MAX_DP, "Begrenzung auf das Spielmaximum");
		dp.reset();
		check(dp.observe(view(4012, 999_999_999, 999_999_999), 2) == -1, "Nach Zurücksetzen nur Basis");
		check(Arrays.equals(TagForce3Save.dpBytes(0x01020304), new byte[] {4, 3, 2, 1}), "DP als u32 LE");
	}

	private static void options() {
		byte[] seen = {0x0a, (byte)0xb8, 0x10}; // lab, options screen: slow messages, very fast animation
		check(TagForce3Save.option(seen, TagForce3Save.Option.MESSAGE_SPEED) == 0, "Nachrichten langsam");
		check(TagForce3Save.option(seen, TagForce3Save.Option.CARD_ANIMATION) == 3, "Kartenanimation sehr schnell");
		check(TagForce3Save.option(seen, TagForce3Save.Option.DUEL_EFFECTS) == 1, "Duelleffekte an");
		check(TagForce3Save.option(seen, TagForce3Save.Option.CONFIRM_ACTIVATION) == 1, "Aktivierung bestätigen an");
		check(TagForce3Save.option(seen, TagForce3Save.Option.AUTO_DRAW) == 0, "Automatisch ziehen aus");
		check(TagForce3Save.option(seen, TagForce3Save.Option.MANUAL_PLACEMENT) == 0, "Kartenplatzierung automatisch");
		check(TagForce3Save.option(seen, TagForce3Save.Option.DESTINY_DRAW) == 1, "Destiny-Draw an");
		byte[] fast = TagForce3Save.withOption(seen, TagForce3Save.Option.MESSAGE_SPEED, 2);
		fast = TagForce3Save.withOption(fast, TagForce3Save.Option.DUEL_EFFECTS, 0);
		fast = TagForce3Save.withOption(fast, TagForce3Save.Option.AUTO_DRAW, 1);
		check(fast[0] == 0x2a && fast[1] == (byte)0x98 && fast[2] == 0x11, "Bits einzeln gesetzt");
		check((fast[0] & 7) == 2 && (fast[0] & 0x08) == 0x08, "Sprache und Tutorial bleiben");
		check((fast[2] & 0x06) == (seen[2] & 0x06), "Ketten-Dialog bleibt");
		check(Arrays.equals(TagForce3Save.withOption(fast, TagForce3Save.Option.AUTO_DRAW, 0),
			new byte[] {0x2a, (byte)0x98, 0x10}), "Zurücksetzen eines Bits");
		failure(() -> TagForce3Save.withOption(seen, TagForce3Save.Option.MESSAGE_SPEED, 3), "Wert außerhalb");
		failure(() -> TagForce3Save.withOption(seen, TagForce3Save.Option.DUEL_EFFECTS, -1), "Negativer Wert");
		failure(() -> TagForce3Save.option(new byte[2], TagForce3Save.Option.AUTO_DRAW), "Falsche Optionslänge");
	}


	private static void cardsSynthetic() {
		int[] ids = new int[TagForce3Save.CARD_COUNT];
		for (int i = 0; i < ids.length; i++) ids[i] = 3720 + i;
		TagForce3Save.checkIds(ids);
		failure(() -> TagForce3Save.checkIds(Arrays.copyOf(ids, 10)), "Falsche Kartenanzahl");
		int[] unsorted = ids.clone();
		unsorted[5] = unsorted[4];
		failure(() -> TagForce3Save.checkIds(unsorted), "Unsortierte Karten-IDs");
		byte[] records = new byte[TagForce3Save.CARD_BYTES];
		for (int i = 0; i < TagForce3Save.CARD_COUNT; i++) records[i * 4 + 2] = 3;
		set(records, 0, 0x0104, 3);   // owned once, seen
		set(records, 1, 0x0204, 1);   // limited, owned twice
		set(records, 2, 0x0000, 0);   // forbidden, missing
		set(records, 3, 0x0000, 0);   // token: status 0 but not listed
		set(records, 4, 0x8000, 3);   // unknown high bit is kept
		Map<Integer, Integer> list = new HashMap<>();
		list.put(ids[1], 1);
		list.put(ids[2], 0);
		check(TagForce3Save.listState(records, ids, list) == TagForce3Save.ListState.GAME, "Spielliste aktiv");
		byte[] one = TagForce3Save.fill(records, ids, list, 1);
		check(u16(one, 0) == 0x0104 && u16(one, 1) == 0x0204, "Vorhandene Karten bleiben");
		check(u16(one, 2) == 0x0102 && u16(one, 3) == 0, "Fehlende Karte neu markiert, Spielmarke unverändert");
		check(u16(one, 4) == 0x8102, "Unbekanntes Bit bleibt erhalten");
		check(status(one, 2) == 0 && status(one, 1) == 1, "Ergänzen ändert keinen Bannlistenstatus");
		byte[] three = TagForce3Save.fill(one, ids, list, 3);
		check(u16(three, 0) == 0x0304 && u16(three, 1) == 0x0304 && u16(three, 2) == 0x0302 && u16(three, 3) == 0, "Drei Exemplare");
		check(TagForce3Save.owned(three, ids, list) == TagForce3Save.CARD_COUNT - 1, "Alle sammelbaren Karten vorhanden");
		failure(() -> TagForce3Save.fill(records, ids, list, 0), "Null Exemplare");
		failure(() -> TagForce3Save.fill(new byte[8], ids, list, 1), "Falsche Bestandsgröße");
		byte[] lifted = TagForce3Save.applyList(records, ids, list, true);
		check(TagForce3Save.listState(lifted, ids, list) == TagForce3Save.ListState.LIFTED, "Bannliste aufgehoben");
		check(status(lifted, 3) == 0 && u16(lifted, 1) == 0x0204, "Spielmarke und Bestand unverändert");
		check(Arrays.equals(TagForce3Save.applyList(lifted, ids, list, false), records), "Spielliste wiederhergestellt");
		byte[] mixed = records.clone();
		mixed[2 * 4 + 2] = 3;
		check(TagForce3Save.listState(mixed, ids, list) == TagForce3Save.ListState.OTHER, "Teilweise geänderte Liste erkannt");
	}

	private static void friendship() {
		check(TagForce3Save.friendshipCap(new byte[] {1, 1, 0x2e, 0}) == 1000, "Kapitel 1: Grenze 1000");
		check(TagForce3Save.friendshipCap(new byte[] {8, 0, 0, 0}) == 8000 && TagForce3Save.friendshipCap(new byte[] {9, 0, 0, 0}) == 8000, "Kapitel 8 und 9: 8000");
		check(TagForce3Save.friendshipCap(new byte[4]) == 0 && TagForce3Save.friendshipCap(new byte[] {10, 0, 0, 0}) == 0, "Außerhalb der Story keine Grenze");
		check(TagForce3Save.friendshipCap(null) == 0, "Fehlendes Kapitel");
		byte[] block = new byte[TagForce3Save.FRIEND_BYTES];
		ByteBuffer b = ByteBuffer.wrap(block).order(ByteOrder.LITTLE_ENDIAN);
		b.putShort(2 * 24 + 22, (short)300).putShort(3 * 24 + 22, (short)1500).putShort(2 * 24, (short)1);
		byte[] one = TagForce3Save.raiseFriendship(block, new int[] {2}, 1000);
		check(TagForce3Save.friendship(one, 2) == 1000 && TagForce3Save.friendship(one, 3) == 1500, "Einzelner Charakter auf Grenze, andere unverändert");
		check(TagForce3Save.friendship(one, 0) == 0 && TagForce3Save.friendship(one, 1) == 0, "Spieler-Datensätze unberührt");
		check(one[2 * 24] == 1, "Deckliste unverändert");
		byte[] all = TagForce3Save.raiseFriendship(block, null, 1000);
		check(TagForce3Save.friendship(all, 141) == 1000 && TagForce3Save.friendship(all, 3) == 1500, "Alle bis zur Grenze, höhere Werte bleiben");
		check(TagForce3Save.friendship(all, 1) == 0, "Charakter 1 nicht berührt");
		failure(() -> TagForce3Save.raiseFriendship(block, null, 0), "Ohne Kapitel nicht schreiben");
		failure(() -> TagForce3Save.raiseFriendship(new byte[10], null, 1000), "Falsche Blockgröße");
		TagForce3Save.FriendMultiplier m = new TagForce3Save.FriendMultiplier();
		check(m.observe(block, 3000, true, 2) == null, "Erste Beobachtung setzt Basis");
		byte[] gain = block.clone();
		ByteBuffer.wrap(gain).order(ByteOrder.LITTLE_ENDIAN).putShort(2 * 24 + 22, (short)400);
		int[] changes = m.observe(gain, 3000, true, 3);
		check(changes != null && changes.length == 3 && changes[0] == 2 && changes[1] == 400 && changes[2] == 600, "Gewinn 100 mal 3");
		m.wrote(2, 600);
		byte[] after = gain.clone();
		ByteBuffer.wrap(after).order(ByteOrder.LITTLE_ENDIAN).putShort(2 * 24 + 22, (short)600);
		check(m.observe(after, 3000, true, 3) == null, "Eigener Schreibvorgang kein Gewinn");
		byte[] near = after.clone();
		ByteBuffer.wrap(near).order(ByteOrder.LITTLE_ENDIAN).putShort(2 * 24 + 22, (short)950);
		check(m.observe(near, 1000, true, 5)[2] == 1000, "Begrenzung auf Kapitelgrenze");
		byte[] loaded = near.clone();
		ByteBuffer.wrap(loaded).order(ByteOrder.LITTLE_ENDIAN).putShort(3 * 24 + 22, (short)1600);
		check(m.observe(loaded, 3000, false, 2) == null, "Spielstand geladen: kein Gewinn");
		byte[] drop = loaded.clone();
		ByteBuffer.wrap(drop).order(ByteOrder.LITTLE_ENDIAN).putShort(3 * 24 + 22, (short)1000);
		check(m.observe(drop, 3000, true, 2) == null, "Verlust bleibt unverändert");
		byte[] huge = drop.clone();
		ByteBuffer.wrap(huge).order(ByteOrder.LITTLE_ENDIAN).putShort(4 * 24 + 22, (short)3000);
		check(m.observe(huge, 8000, true, 2) == null, "Sprung über 2000 gilt nicht als Gewinn");
		check(m.observe(huge, 8000, true, 1) == null, "Faktor 1 ist aus");
	}

	private static void currentStats() {
		ByteBuffer w = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN);
		w.putInt(0, 1100).putInt(4, 1200).putInt(8, 0x0F);
		int[] stats = TagForce3Profile.currentStats(w.array());
		check(stats != null && stats[0] == 1100 && stats[1] == 1200, "Feldkarte 1100/1200 (Laborspur)");
		w.putInt(0, 0).putInt(4, 0);
		stats = TagForce3Profile.currentStats(w.array());
		check(stats != null && stats[0] == 0 && stats[1] == 0, "Echte 0/0 auf dem Feld bleiben sichtbar");
		check(TagForce3Profile.currentStats(new byte[12]) == null, "Handkarte oder Zauber: leerer Feldblock");
		w.putInt(0, 0).putInt(4, 2100);
		check(TagForce3Profile.currentStats(w.array())[1] == 2100, "Nur DEF gesetzt");
		w.putInt(0, -1);
		check(TagForce3Profile.currentStats(w.array()) == null, "Negativ: ungültig");
		check(TagForce3Profile.currentStats(new byte[8]) == null && TagForce3Profile.currentStats(null) == null, "Falsche Größe");
		check(TagForce3Profile.OFFSETS[TagForce3Profile.CURRENT_WATCH] == 0x95A28
			&& TagForce3Profile.SIZES[TagForce3Profile.CURRENT_WATCH] == 12
			&& TagForce3Profile.MODULES[TagForce3Profile.CURRENT_WATCH].equals("modduel_draw"), "Watch für aktuelle Werte");
	}


	private static void duoField() {
		int[][] cases = {{0x87, 1}, {0xC7, 1}, {0x8F, 0}, {0xCF, 0}, {0x80, 0}, {0xC0, 0}, {0x00, 0}};
		for (int[] c : cases) {
			check(TagForce3Profile.fieldShown(new byte[] {(byte)c[0], 0, 0, 0}) == (c[1] == 1),
				String.format("Ebenenflags 0x%02X: Spielfeld %s", c[0], c[1] == 1 ? "sichtbar" : "verdeckt"));
		}
		check(!TagForce3Profile.fieldShown(null) && !TagForce3Profile.fieldShown(new byte[2]), "Ohne Watch kein Ausschnitt");
		check(TagForce3Profile.SCENE_LAG == 6 && TagForce3Profile.CROP_NEAR_AGE == 5 - 1 && TagForce3Profile.CROP_FAR_AGE == 5 + 1,
			"Fenster um den gemessenen Bildversatz von 6 Frames (Bild zeigt Abtastung von vor 5 Frames)");
		int[] c = TagForce3Profile.FIELD_CROP;
		check(c[0] == 146 && c[1] == 26 && c[2] == 480 && c[3] == 272, "Ausschnitt ohne Kartenpanel, LP- und Spielzugleiste");
		check(TagForce3Profile.FIELD_FLAGS == 0xA99D0 && TagForce3Profile.FIELD_MASK == 0x0F && TagForce3Profile.FIELD_VALUE == 0x07,
			"Regel: modduel_draw + 0xA99D0, Bits 0-3 = 0111");
	}

	private static void boosters() {
		byte[] packs = new byte[TagForce3Save.BOOSTER_BYTES];
		failure(() -> TagForce3Save.unlockBoosters(packs), "Vor dem Storystart nicht schreiben");
		for (int i = 0; i < TagForce3Save.BOOSTER_COUNT; i++) packs[i * 42] = (byte)0xAA;
		packs[1] = 2;
		packs[42 + 1] = 1;
		packs[84 + 1] = 4;
		packs[126 + 1] = (byte)0x80;
		packs[5] = 7;
		check(TagForce3Save.boostersReady(packs) && TagForce3Save.boostersOnSale(packs) == 1, "Ein Pack im Sortiment");
		byte[] open = TagForce3Save.unlockBoosters(packs);
		check(open[1] == 2 && open[43] == 2 && open[85] == 6 && (open[127] & 0xFF) == 0x82, "Setzer wie im Spiel, Bit 2 und obere Bits bleiben");
		check(open[5] == 7 && open[0] == (byte)0xAA, "Übrige Felder unverändert");
		check(TagForce3Save.boostersOnSale(open) == TagForce3Save.BOOSTER_COUNT - 1, "47 von 48 mit Zustand 2 (eins trägt Bit 2)");
		failure(() -> TagForce3Save.boostersReady(new byte[5]), "Falsche Boostergröße");
		check(TagForce3Save.shopState(new byte[] {8, 0, 0, 0}) == TagForce3Save.SHOP_OPENING, "Öffnungsanimation");
		check(TagForce3Save.shopState(null) == -1 && TagForce3Save.shopState(new byte[2]) == -1, "Kein Laden geladen");
	}

	/** RAM dump of a separate test state: resolve the work area exactly like the bridge does. */
	private static void realDump(Path path, int[] ids, Map<Integer, Integer> banlist) throws IOException {
		byte[] ram = Files.readAllBytes(path);
		ByteBuffer data = ByteBuffer.wrap(ram).order(ByteOrder.LITTLE_ENDIAN);
		int slot = data.getInt(MAIN_MODULE + TagForce3Save.INDEX - RAM);
		int base = MAIN_MODULE + TagForce3Save.BASE + TagForce3Save.INDEX_SCALE * slot - RAM;
		byte[] header = Arrays.copyOfRange(ram, base, base + TagForce3Save.HEADER_SIZE);
		byte[] profile = Arrays.copyOfRange(ram, base + TagForce3Save.PROFILE, base + TagForce3Save.PROFILE + TagForce3Save.PROFILE_SIZE);
		TagForce3Save.View view = new TagForce3Save.View(header, profile);
		String name = path.getFileName().toString();
		check(view.loaded, name + ": Spielstand über Slotindex aufgelöst");
		// All lab sessions ran the German test save; .local/probe/lang-save switched it in the game's own
		// "Language Settings" (not saved): dumps it_*, fr_*, es_*, en_* hold that language.
		TagForce3Data.Language language = TagForce3Data.Language.DE;
		for (TagForce3Data.Language l : TagForce3Data.Language.values()) if (name.startsWith(l.tag + "_")) language = l;
		check(TagForce3Save.language(view) == language, name + ": Spielsprache " + language + " aus +0xFE04");
		byte[] records = Arrays.copyOfRange(ram, base + TagForce3Save.CARDS, base + TagForce3Save.CARDS + TagForce3Save.CARD_BYTES);
		check(TagForce3Save.listState(records, ids, banlist) == TagForce3Save.ListState.GAME, name + ": Spielstand trägt die Disc-Bannliste");
		int owned = TagForce3Save.owned(records, ids, banlist);
		check(owned > 0 && owned < 200, name + ": Startbestand plausibel (" + owned + " Karten)");
		int tokens = 0;
		for (int i = 0; i < TagForce3Save.CARD_COUNT; i++) if (!TagForce3Save.collectible(records, i, ids[i], banlist)) tokens++;
		check(tokens == 52, name + ": 52 Spielmarken und Münzen ausgenommen");
		byte[] filled = TagForce3Save.fill(records, ids, banlist, 3);
		check(TagForce3Save.owned(filled, ids, banlist) == TagForce3Save.CARD_COUNT - tokens, name + ": alle sammelbaren Karten ergänzt");
		byte[] lifted = TagForce3Save.applyList(filled, ids, banlist, true);
		check(Arrays.equals(TagForce3Save.applyList(lifted, ids, banlist, false), filled), name + ": Bannliste umkehrbar");
		byte[] friends = Arrays.copyOfRange(ram, base + TagForce3Save.FRIENDS, base + TagForce3Save.FRIENDS + TagForce3Save.FRIEND_BYTES);
		int maxFriend = 0;
		for (int id = 2; id < 142; id++) maxFriend = Math.max(maxFriend, TagForce3Save.friendship(friends, id));
		check(maxFriend <= TagForce3Save.MAX_FRIENDSHIP, name + ": Freundschaft im Wertebereich");
		int cap = TagForce3Save.friendshipCap(Arrays.copyOfRange(ram, base + TagForce3Save.CHAPTER, base + TagForce3Save.CHAPTER + 4));
		check(cap == 0 || cap == 1000, name + ": Kapitelgrenze " + cap);
		byte[] packs = Arrays.copyOfRange(ram, base + TagForce3Save.BOOSTERS, base + TagForce3Save.BOOSTERS + TagForce3Save.BOOSTER_BYTES);
		boolean ready = TagForce3Save.boostersReady(packs);
		int onSale = ready ? TagForce3Save.boostersOnSale(packs) : -1;
		check(!name.startsWith("lb2") || onSale == 26, name + ": Booster " + (ready ? onSale + " im Sortiment" : "noch nicht angelegt"));
		check(!name.startsWith("e2e0") || !ready, name + ": Booster vor dem Storystart nicht angelegt");
	}

	private static TagForce3Save.View view(int time, int dp, int total) {
		return TagForce3Save.View.of(frame(0x00030000, time, dp, total, new byte[] {0x0a, (byte)0xa8, 0x10}));
	}

	private static byte[] frame(int header, int time, int dp, int total, byte[] options) {
		ByteBuffer b = ByteBuffer.allocate(TagForce3Save.HEADER_SIZE + TagForce3Save.PROFILE_SIZE).order(ByteOrder.LITTLE_ENDIAN);
		b.putInt(0, header).putInt(TagForce3Save.PLAY_TIME, time);
		int p = TagForce3Save.HEADER_SIZE - TagForce3Save.PROFILE;
		b.putShort(TagForce3Save.HEADER_SIZE, (short)'P');
		b.putInt(p + TagForce3Save.DP, dp).putInt(p + TagForce3Save.DP_TOTAL, total);
		for (int i = 0; i < options.length; i++) b.put(p + TagForce3Save.OPTIONS + i, options[i]);
		return b.array();
	}

	private static void set(byte[] records, int index, int value, int status) {
		ByteBuffer.wrap(records).order(ByteOrder.LITTLE_ENDIAN).putShort(index * 4, (short)value).putShort(index * 4 + 2, (short)status);
	}

	private static int u16(byte[] records, int index) { return ByteBuffer.wrap(records).order(ByteOrder.LITTLE_ENDIAN).getShort(index * 4) & 0xFFFF; }
	private static int status(byte[] records, int index) { return records[index * 4 + 2] & 3; }

	private static int count(Map<Integer, Integer> list, int status) {
		int n = 0;
		for (int value : list.values()) if (value == status) n++;
		return n;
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
