package org.ppsspp.ppsspp.duo.games.tagforce;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

public final class TagForce3Test {
	private static final int ID = 4111;
	private static final int OTHER = 4112;
	private static int checks;

	public static void main(String[] args) throws IOException {
		catalog();
		art();
		duel();
		discReads();
		discIdentity();
		workerCompletion();
		languages();
		if (args.length == 1) fiveLanguages(Path.of(args[0]));
		System.out.println(checks + " Host-Prüfungen bestanden");
	}

	private static void catalog() {
		byte[] bytes = catalogFixture();
		TagForce3Data.Catalog catalog = new TagForce3Data.Catalog(bytes);
		check(Arrays.equals(catalog.ids(), new int[] { ID, OTHER }), "Karten-IDs");
		TagForce3Data.Card card = catalog.card(ID);
		check(card.name.equals("Übung A"), "Deutscher UTF-16LE-Name");
		check(card.description.equals("Prüfe Übung B!"), "Huffman, Wörterbuch und Kartenname");
		check(card.attack == 1750 && card.defense == 2030, "ATK und DEF mit Zehnerrundung");
		check(card.level == 4 && card.attribute.equals("ERDE") && card.type.equals("Drache / Effektmonster"), "Monsterdaten");
		check(!catalog.card(OTHER).monster && catalog.card(OTHER).type.equals("Zauberkarte"), "Zauberkarte ohne Monsterwerte");
		check(catalog.card(9999) == null, "Unbekannte Karte");
		failure(() -> new TagForce3Data.Catalog(Arrays.copyOf(bytes, bytes.length - 1)), "Abgeschnittenes Archiv");
		byte[] bad = bytes.clone();
		ByteBuffer.wrap(bad).order(ByteOrder.LITTLE_ENDIAN).putInt(20, Integer.MAX_VALUE);
		failure(() -> new TagForce3Data.Catalog(bad), "EHP-Offset außerhalb des Archivs");
		failure(() -> new TagForce3Data.Catalog(catalogFixture(1)), "Zwei Karten-IDs für dieselbe Zeile");
	}

	private static void art() {
		ByteBuffer prefix = little(80);
		prefix.putInt(0, 0x1a4a5043).putInt(4, 163840 * 3 + 2048).putInt(16, 32)
			.putInt(20, ID).putInt(24, ID + 2).putInt(28, 48).putInt(32, 80);
		prefix.putInt(48, 1).putInt(64, 0x80000000 | 72).putInt(72, 0x80000000 | 81);
		TagForce3Data.ArtIndex index = new TagForce3Data.ArtIndex(prefix.array());
		check(index.slotSize() == 163840 && index.slotOffset(ID) == 2048, "CPJ-Sektor");
		check(index.slotOffset(ID + 1) == -1 && index.slotOffset(ID - 1) == -1, "Fehlendes Bild");
		check(index.slotOffset(ID + 2) == 81 * 2048, "CPJ-Alternativmotiv");
		TagForce3Data.Catalog catalog = new TagForce3Data.Catalog(catalogFixture());
		failure(() -> index.checkCoverage(catalog), "Fehlende und überschüssige CPJ-Karten");
		prefix.putInt(56, 0x80000000 | 72).putInt(64, 0);
		new TagForce3Data.ArtIndex(prefix.array()).checkCoverage(catalog);
		check(true, "Vollständige CPJ-Kartenzuordnung");
		prefix.putInt(56, 0);
		prefix.putInt(64, 0x80000000 | 48);
		failure(() -> new TagForce3Data.ArtIndex(prefix.array()).slotOffset(ID + 2), "Ungültiger CPJ-Zeiger");

		byte[] header = new byte[160];
		byte[] magic = {(byte) 255, (byte) 216, (byte) 255, (byte) 224, 0, 16, 'J', 'F', 'I', 'F'};
		System.arraycopy(magic, 0, header, 0, magic.length);
		header[158] = (byte) 255;
		header[159] = (byte) 192;
		byte[] encoded = header.clone();
		for (int i = 0; i < encoded.length; i++) encoded[i] ^= 0x5c;
		check(Arrays.equals(header, TagForce3Data.jpegHeader(encoded)), "JPEG-Header aus PSP-Modul");
		byte[] slot = Arrays.copyOf(header, 196);
		byte[] frame = {0, 17, 8, 2, 0, 2, 0, 3, 1, 34, 0, 2, 17, 1, 3, 17, 1};
		System.arraycopy(frame, 0, slot, 160, frame.length);
		byte[] scan = {(byte) 255, (byte) 218, 0, 2, 3, (byte) 255, 0, 2, (byte) 255, (byte) 217};
		System.arraycopy(scan, 0, slot, 177, scan.length);
		int length = 177 + scan.length;
		byte[] masked = mask(slot.clone());
		check(Arrays.equals(Arrays.copyOf(slot, length), TagForce3Data.jpeg(masked, header)), "Entmaskierung bis zur JPEG-Endmarke");
		slot[164] = 1;
		failure(() -> TagForce3Data.jpeg(mask(slot), header), "Unerwartete Bildmaße");
	}

	private static void duel() {
		int state = TagForce3Profile.SIZES[0], turn = state + TagForce3Profile.SIZES[1];
		ByteBuffer frame = little(turn + TagForce3Profile.SIZES[2]);
		frame.putInt(0, ID).putInt(state + 0x0C, 5900).putInt(state + 0x10, 8000)
			.putInt(state + 0x2C, 1).putInt(state + 0x38, 3).putInt(turn, 7);
		TagForce3Profile.Duel duel = TagForce3Profile.decode(frame.array());
		check(duel != null && duel.cardId == ID && duel.ownLp == 5900 && duel.opponentLp == 8000, "Duelldaten in einem Frame");
		check(duel.side == 1 && duel.phase == 3 && duel.turn == 8, "Seite, Phase und nullbasierter Spielzug");
		TagForce3Profile.Tracker tracker = new TagForce3Profile.Tracker();
		tracker.observe(frame.array());
		frame.putInt(state + 0x38, 7).putInt(state + 0x0C, 5700);
		duel = tracker.observe(frame.array());
		check(duel.cutscene && duel.phase == 3 && duel.cardId == ID && duel.ownLp == 5700, "Cutscene hält den letzten öffentlichen Zustand");
		check(new TagForce3Profile.Tracker().observe(frame.array()) == null, "Intro in neuer RAM-Epoche bleibt leer");
		frame.putInt(0, OTHER);
		check(tracker.observe(frame.array()).cardId == 0, "Cutscene zeigt keine neue Karten-ID");
		frame.putInt(0, -1);
		check(tracker.observe(frame.array()).cardId == 0, "Verdeckte oder leere Auswahl bleibt verborgen");
		frame.putInt(state + 0x38, 8).putInt(state + 0x2C, 2);
		duel = TagForce3Profile.decode(frame.array());
		check(duel.phase == 8 && duel.side == 2 && duel.ownLp == 5700, "Unbekannte Phase und Seite behalten gültige LP");
		frame.putInt(0, ID).putInt(state + 0x0C, 0);
		duel = tracker.observe(frame.array());
		check(duel.ownLp == 0 && duel.cardId == 0 && duel.finished(), "Niederlage ohne alte Karte");
		frame.putInt(state + 0x0C, 8000).putInt(state + 0x10, 0);
		duel = tracker.observe(frame.array());
		check(duel.opponentLp == 0 && duel.cardId == 0 && duel.finished(), "Sieg mit gegnerischen 0 LP");
		frame.putInt(state + 0x10, 8000).putInt(state + 0x38, 7).putInt(turn, 0);
		check(tracker.observe(frame.array()) == null, "Revanche-Intro übernimmt keinen Endzustand");
		frame.putInt(state + 0x38, 0);
		duel = tracker.observe(frame.array());
		check(!duel.finished() && duel.phase == 0 && duel.turn == 1, "Neue Ziehphase startet in Spielzug eins");
		frame.putInt(turn, -1);
		check(TagForce3Profile.decode(frame.array()).turn == 0, "Ungültiger Zähler bleibt unbekannt");
		check(TagForce3Profile.decode(new byte[7]) == null, "Unvollständiger Snapshot");
		check(TagForce3Profile.decode(new byte[frame.capacity()]) == null, "Inaktives Duell");
		failure(() -> TagForce3Profile.checkHash(new byte[2], "0".repeat(64)), "Abweichender Fingerabdruck");
	}

	private static void languages() {
		check(TagForce3Data.Language.fromEmulator("de_DE") == TagForce3Data.Language.DE
			&& TagForce3Data.Language.fromEmulator("en_US") == TagForce3Data.Language.EN, "Emulatorsprachen");
		check(TagForce3Data.Language.fromEmulator("fr_FR") == TagForce3Data.Language.FR
			&& TagForce3Data.Language.fromEmulator("it_IT") == TagForce3Data.Language.IT
			&& TagForce3Data.Language.fromEmulator("es_LA") == TagForce3Data.Language.ES
			&& TagForce3Data.Language.fromEmulator("es-ES") == TagForce3Data.Language.ES, "Emulatorsprachen FR/IT/ES");
		check(TagForce3Data.Language.fromEmulator("pt_BR") == TagForce3Data.Language.EN
			&& TagForce3Data.Language.fromEmulator("ja_JP") == TagForce3Data.Language.EN
			&& TagForce3Data.Language.fromEmulator(null) == TagForce3Data.Language.EN
			&& TagForce3Data.Language.fromEmulator("") == TagForce3Data.Language.EN
			&& TagForce3Data.Language.fromEmulator("des") == TagForce3Data.Language.EN, "Nicht unterstützte Sprache: Englisch");
		// Game numbers: BOOT.BIN table jpn, eng, ger, fra, ita, spa (vaddr 0x74C88); 0 = before boot / Japanese.
		TagForce3Data.Language[] game = {null, TagForce3Data.Language.EN, TagForce3Data.Language.DE, TagForce3Data.Language.FR,
			TagForce3Data.Language.IT, TagForce3Data.Language.ES, null, null};
		for (int code = 0; code < 8; code++) check(TagForce3Data.Language.fromGame(code) == game[code], "Spielsprache " + code);
		check(TagForce3Data.Language.fromTag("it") == TagForce3Data.Language.IT && TagForce3Data.Language.fromTag("auto") == null
			&& TagForce3Data.Language.fromTag("") == null && TagForce3Data.Language.fromTag(null) == null, "Gespeicherte Wahl");
		check(Arrays.equals(TagForce3Data.Language.CHOICES, new TagForce3Data.Language[] {null, TagForce3Data.Language.DE,
			TagForce3Data.Language.EN, TagForce3Data.Language.ES, TagForce3Data.Language.FR, TagForce3Data.Language.IT}),
			"Auswahl: Automatisch, Deutsch, English, Español, Français, Italiano");
		var none = java.util.EnumSet.noneOf(TagForce3Data.Language.class);
		var it = TagForce3Data.Language.IT;
		var fr = TagForce3Data.Language.FR;
		var de = TagForce3Data.Language.DE;
		var en = TagForce3Data.Language.EN;
		check(TagForce3Data.Language.shown(null, it, de, "de_DE", none) == it, "Automatisch folgt der Spielsprache, nicht dem Emulator");
		check(TagForce3Data.Language.shown(fr, it, de, "de_DE", none) == fr, "Manuelle Wahl hat Vorrang");
		check(TagForce3Data.Language.shown(null, null, it, "de_DE", none) == it, "Vor der Erkennung: zuletzt gesehene Spielsprache");
		check(TagForce3Data.Language.shown(null, null, null, "es_ES", none) == TagForce3Data.Language.ES, "Erster Start: Emulatorsprache");
		check(TagForce3Data.Language.shown(null, null, null, "nl_NL", none) == en, "Erster Start, nicht unterstützt: Englisch");
		check(TagForce3Data.Language.shown(null, it, null, "de_DE", java.util.EnumSet.of(it)) == en, "Beschädigtes Archiv: Englisch");
		check(TagForce3Data.Language.shown(fr, it, null, "de_DE", java.util.EnumSet.of(fr)) == en, "Gewähltes Archiv beschädigt: Englisch");
		check(TagForce3Data.Language.shown(null, en, null, "de_DE", java.util.EnumSet.of(en)) == en,
			"Englisch selbst beschädigt: bleibt Englisch (Meldung Disc ungültig)");
		check(TagForce3Terms.languages() == TagForce3Data.Language.values().length, "Begriffe für jede Sprache");
		var names = new java.util.HashSet<String>();
		for (var language : TagForce3Data.Language.values()) {
			check(language.size >= 500_000 && language.size <= TagForce3Data.CATALOG_SIZE && language.hash.length() == 64, language + " Archivkennung");
			names.add(language.name);
		}
		check(names.equals(java.util.Set.of("English", "Deutsch", "Français", "Italiano", "Español")), "Eigennamen der Sprachen");
	}

	/**
	 * The five card archives of the disc (17,765 entries): same ids and card values in every language,
	 * complete texts without broken characters or unresolved references, the HD art index covers every
	 * card, the French/Italian/Spanish terms are the game's own (DLG_Text), and a damaged archive is refused.
	 */
	private static void fiveLanguages(Path disc) throws IOException {
		var catalogs = new java.util.EnumMap<TagForce3Data.Language, TagForce3Data.Catalog>(TagForce3Data.Language.class);
		Path artIndex = disc.resolve("cardj_a.index");
		TagForce3Data.ArtIndex art = Files.isReadable(artIndex) ? new TagForce3Data.ArtIndex(Files.readAllBytes(artIndex)) : null;
		int entries = 0;
		for (var language : TagForce3Data.Language.values()) {
			byte[] bytes = Files.readAllBytes(disc.resolve(language.archive));
			check(bytes.length == language.size, language + " Archivgröße");
			TagForce3Profile.checkHash(bytes, language.hash);
			long start = System.nanoTime();
			var catalog = new TagForce3Data.Catalog(bytes, language);
			int longest = 0, longestId = 0, longestName = 0;
			for (int id : catalog.ids()) {
				var card = catalog.card(id);
				entries++;
				check(!card.name.isBlank() && !card.description.isBlank() && !card.type.isBlank(), language + " vollständige Karte");
				// Spells and traps have no attribute; three tokens (3911, 3913, 3927) have neither attribute nor race.
				check(card.monster ? card.attributeCode == 0 || !card.attribute.isEmpty() : card.attribute.isEmpty(),
					language + " Attribut nur bei Monstern");
				check(clean(card.name) && clean(card.description), language + " Zeichen und Verweise " + id);
				if (card.description.length() > longest) {
					longest = card.description.length();
					longestId = id;
				}
				longestName = Math.max(longestName, card.name.length());
			}
			long ms = (System.nanoTime() - start) / 1_000_000;
			check(catalog.ids().length == 3553, language + " 3.553 Karten");
			if (art != null) art.checkCoverage(catalog);
			System.out.println(language + ": 3553 Karten in " + ms + " ms, längster Text " + longest + " Zeichen (Karte " + longestId
				+ "), längster Name " + longestName + " Zeichen" + (art != null ? ", HD-Index vollständig" : ""));
			catalogs.put(language, catalog);
			terms(language, bytes, catalog);
			damaged(language, bytes);
		}
		check(entries == 17765, "17.765 Karteneinträge in fünf Archiven");
		var en = catalogs.get(TagForce3Data.Language.EN);
		for (var catalog : catalogs.values()) {
			check(Arrays.equals(en.ids(), catalog.ids()), "Identische Karten-IDs in allen Sprachen");
			for (int id : en.ids()) {
				var a = en.card(id);
				var b = catalog.card(id);
				check(a.attack == b.attack && a.defense == b.defense && a.level == b.level && a.category == b.category
					&& a.attributeCode == b.attributeCode, "Gleiche Kartenwerte in allen Sprachen");
			}
		}
		check(catalogs.get(TagForce3Data.Language.EN).card(4007).name.equals("Blue-Eyes White Dragon")
			&& catalogs.get(TagForce3Data.Language.DE).card(4007).name.equals("Blauäugiger w. Drache")
			&& catalogs.get(TagForce3Data.Language.FR).card(4007).name.equals("Dragon Blanc aux Yeux Bleus")
			&& catalogs.get(TagForce3Data.Language.IT).card(4007).name.equals("Drago Bianco Occhi Blu")
			&& catalogs.get(TagForce3Data.Language.ES).card(4007).name.equals("Dragón Blanco de Ojos Azules"), "Sprachabhängige Titel");
		// Italian lab duel (.local/probe/lang-save, game language Italian): what the game shows for cards 6192 and 6458.
		var spy = catalogs.get(TagForce3Data.Language.IT).card(6192);
		check(spy.name.equals("Esperto di Spionaggio Tattico") && spy.type.equals("Guerriero / Effetto") && spy.attribute.equals("TERRA")
			&& spy.level == 3 && spy.attack == 1300 && spy.defense == 1200, "Italienisch wie im Spiel: Esperto di Spionaggio Tattico");
		var sword = catalogs.get(TagForce3Data.Language.IT).card(6458);
		check(sword.name.equals("Spada Divina - Lama della Fenice") && sword.type.equals("Magia / Equipaggiamento"),
			"Italienisch wie im Spiel: Spada Divina - Lama della Fenice");
		// French, Spanish and English lab duels (same session, game language switched in the game's menu).
		var exiled = catalogs.get(TagForce3Data.Language.FR).card(5323);
		check(exiled.name.equals("La Troupe Exilée") && exiled.type.equals("Guerrier / Effet") && exiled.attribute.equals("TERRE")
			&& exiled.attack == 1000 && exiled.defense == 1000, "Französisch wie im Spiel: La Troupe Exilée");
		check(catalogs.get(TagForce3Data.Language.FR).card(4692).name.equals("Ruines Étendues"), "Französisch wie im Spiel: Ruines Étendues");
		var force = catalogs.get(TagForce3Data.Language.ES).card(5323);
		check(force.name.equals("Fuerza Exiliada") && force.type.equals("Guerrero / Efecto") && force.attribute.equals("TIERRA"),
			"Spanisch wie im Spiel: Fuerza Exiliada");
		check(catalogs.get(TagForce3Data.Language.ES).card(4692).name.equals("Ruina Generalizada"), "Spanisch wie im Spiel: Ruina Generalizada");
		var ninja = catalogs.get(TagForce3Data.Language.EN).card(5816);
		check(ninja.name.equals("Crimson Ninja") && ninja.type.equals("Warrior / Effect Monster") && ninja.level == 1
			&& ninja.attack == 300 && ninja.defense == 300, "Englisch wie im Spiel: Crimson Ninja");
		check(catalogs.get(TagForce3Data.Language.EN).card(5327).name.equals("The A. Forces")
			&& catalogs.get(TagForce3Data.Language.EN).card(5327).type.equals("Continuous Spell"), "Englisch wie im Spiel: The A. Forces");
		check(catalogs.get(TagForce3Data.Language.FR).card(4007).type.equals("Dragon / Normal")
			&& catalogs.get(TagForce3Data.Language.ES).card(4007).attribute.equals("LUZ"), "Französischer Typ, spanisches Attribut");
	}

	/** No replacement or control characters, private-use glyphs or unresolved $d/$m/$R references. */
	private static boolean clean(String text) {
		for (char c : text.toCharArray()) {
			if (c == '\uFFFD' || (c < 32 && c != '\n') || (c >= 0xE000 && c < 0xF900)) return false;
		}
		return !text.contains("$");
	}

	/**
	 * French, Italian and Spanish terms against the archive's own DLG_Text: races 501-522, attributes
	 * 531-537 exactly; every part of a kind name is a game word (spell/trap 523/524/540/541, monster
	 * kinds 551-563, spell and trap kinds 571-577); "Normal" appears in the card texts after the word for monster.
	 */
	private static void terms(TagForce3Data.Language language, byte[] archive, TagForce3Data.Catalog catalog) {
		if (language == TagForce3Data.Language.EN || language == TagForce3Data.Language.DE) return;
		String[] dlg = dlg(archive, language);
		for (int race = 1; race <= 22; race++) {
			check(TagForce3Terms.race(language, race).equals(dlg[500 + race]), language + " Monstertyp " + race + " wie im Spiel");
		}
		for (int attribute = 1; attribute <= 7; attribute++) {
			check(TagForce3Terms.attribute(language, attribute).equals(dlg[530 + attribute]), language + " Attribut " + attribute + " wie im Spiel");
		}
		var words = new java.util.HashSet<String>();
		for (int i : new int[] {523, 524, 540, 541, 571, 572, 573, 574, 575, 576, 577}) words.add(dlg[i].toLowerCase(java.util.Locale.ROOT));
		for (int i = 551; i <= 563; i++) for (String part : dlg[i].split("/")) if (!part.isEmpty()) words.add(part.toLowerCase(java.util.Locale.ROOT));
		for (int kind = 2; kind < TagForce3Terms.kinds(); kind++) {
			String name = TagForce3Terms.kind(language, kind);
			for (String part : name.isEmpty() ? new String[0] : name.split(" / ")) {
				check(words.contains(part.toLowerCase(java.util.Locale.ROOT)), language + " Kartenart „" + part + "“ aus dem Spiel");
			}
		}
		String normal = TagForce3Terms.kind(language, 0) + " " + TagForce3Terms.kind(language, 1);
		int uses = 0;
		for (int id : catalog.ids()) if (catalog.card(id).description.contains(normal)) uses++;
		check(uses >= 50, language + " „" + normal + "“ in den Kartentexten");
		for (int id : catalog.ids()) {
			var card = catalog.card(id);
			if (card.monster && card.type.equals(TagForce3Terms.race(language, 22))) continue;
			check(!card.type.startsWith(" / ") && !card.type.endsWith(" / "), language + " Typzeile vollständig");
		}
	}

	/** DLG_Text of a card archive (EHP member list, u32 offsets in DLG_Indx, UTF-16LE strings). */
	private static String[] dlg(byte[] archive, TagForce3Data.Language language) {
		ByteBuffer b = ByteBuffer.wrap(archive).order(ByteOrder.LITTLE_ENDIAN);
		Map<String, int[]> members = new HashMap<>();
		for (int i = 0; i < b.getInt(12); i++) {
			int name = b.getInt(16 + i * 8), offset = b.getInt(20 + i * 8), end = name;
			while (archive[end] != 0) end++;
			members.put(new String(archive, name, end - name, StandardCharsets.US_ASCII), new int[] {offset, b.getInt(end + 1)});
		}
		int[] index = members.get("DLG_Indx_" + language.suffix + ".bin"), text = members.get("DLG_Text_" + language.suffix + ".bin");
		String[] result = new String[index[1] / 4];
		for (int i = 0; i < result.length; i++) {
			int at = text[0] + b.getInt(index[0] + i * 4);
			StringBuilder value = new StringBuilder();
			for (char c; (c = b.getChar(at)) != 0; at += 2) value.append(c);
			result[i] = value.toString();
		}
		return result;
	}

	/** A changed, cut or incomplete archive never gives a catalog (the app then shows English). */
	private static void damaged(TagForce3Data.Language language, byte[] archive) {
		byte[] changed = archive.clone();
		changed[changed.length / 2] ^= 1;
		failure(() -> TagForce3Profile.checkHash(changed, language.hash), language + " geändertes Archiv: Prüfsumme");
		failure(() -> new TagForce3Data.Catalog(Arrays.copyOf(archive, archive.length / 2), language), language + " abgeschnittenes Archiv");
		byte[] header = archive.clone();
		header[0] = 0;
		failure(() -> new TagForce3Data.Catalog(header, language), language + " zerstörter Archivkopf");
		var other = language == TagForce3Data.Language.EN ? TagForce3Data.Language.DE : TagForce3Data.Language.EN;
		failure(() -> new TagForce3Data.Catalog(archive, other), language + " Archiv mit falscher Sprache");
		java.util.Random random = new java.util.Random(language.ordinal());
		int parsed = 0, refused = 0;
		for (int round = 0; round < 200; round++) {
			byte[] copy = archive.clone();
			for (int e = 0; e < 4; e++) copy[random.nextInt(copy.length)] ^= (byte)(1 << random.nextInt(8));
			try {
				var catalog = new TagForce3Data.Catalog(copy, language);
				for (int id : catalog.ids()) catalog.card(id);
				parsed++;
			} catch (IllegalArgumentException | IndexOutOfBoundsException expected) {
				refused++;
			}
		}
		check(parsed + refused == 200, language + " beschädigte Archive ohne unerwartete Ausnahme");
	}

	private static byte[] catalogFixture() {
		return catalogFixture(0);
	}

	private static byte[] catalogFixture(int extraRow) {
		Map<String, byte[]> files = new LinkedHashMap<>();
		ByteBuffer props = little(24);
		props.position(8);
		props.putShort((short) (ID | 0xc000)).put((byte) (43 | 128)).put((byte) 101)
			.putShort((short) (3 | 5 << 6 | 4 << 10 | 3 << 14)).putShort((short) 2);
		props.putShort((short) OTHER).putInt((27 | 8 << 6) << 16).putShort((short) 46);
		files.put("CARD_Prop.bin", props.array());
		files.put("CARD_IntID.bin", little((OTHER - 3720 + 1) * 2)
			.putShort(0, (short) extraRow).putShort((ID - 3720) * 2, (short) 1)
			.putShort((OTHER - 3720) * 2, (short) 2).array());
		byte[] first = utf16("Übung A\0");
		files.put("CARD_Name_G.bin", utf16("Übung A\0Übung B\0"));
		String desc = "$d000 $m4112!\0";
		Map<Character, String> codes = new HashMap<>();
		ByteBuffer tree = little(512);
		char[] chars = desc.chars().distinct().mapToObj(c -> (char)c).collect(StringBuilder::new, StringBuilder::append, StringBuilder::append).toString().toCharArray();
		tree(tree, chars, 0, chars.length, "", codes);
		files.put("CARD_Huff_G.bin", Arrays.copyOf(tree.array(), tree.position()));
		StringBuilder bits = new StringBuilder();
		for (char c : desc.toCharArray()) bits.append(codes.get(c));
		int second = bits.length();
		bits.append(codes.get('\0'));
		while (bits.length() % 8 != 0) bits.append('0');
		ByteArrayOutputStream packed = new ByteArrayOutputStream();
		for (int pos = 0; pos < bits.length(); pos += 8) packed.write(Integer.parseInt(bits.substring(pos, pos + 8), 2));
		files.put("CARD_Desc_G.bin", packed.toByteArray());
		files.put("CARD_Indx_G.bin", little(24).putLong(0).putInt(0).putInt(0).putInt(first.length).putInt(second).array());
		byte[] phrase = utf16("Prüfe\0");
		files.put("DICT_G.bin", little(16 + phrase.length).putInt(1).putInt(12).putInt(16).putInt(0).put(phrase).array());
		ByteBuffer archive = little(2048);
		archive.putInt(0x03504845).putInt(0).putInt(0x20544f4e).putInt(files.size());
		archive.position(16 + files.size() * 8);
		int i = 0;
		for (Map.Entry<String, byte[]> file : files.entrySet()) {
			int name = archive.position();
			archive.put(file.getKey().getBytes(StandardCharsets.US_ASCII)).put((byte) 0).putInt(file.getValue().length);
			archive.putInt(16 + i * 8, name).putInt(20 + i * 8, archive.position());
			archive.put(file.getValue());
			i++;
		}
		archive.putInt(4, archive.position());
		return Arrays.copyOf(archive.array(), archive.position());
	}

	private static void discReads() {
		byte[] single = {1, 2, 3};
		TagForce3Read art = new TagForce3Read("card.cip", 2048, single.length);
		check(art.matches("card.cip", 2048, 3) && !art.matches("card.cip", 0, 3), "Disc-Anfrage identifizieren");
		check(art.accept(single) == single, "Kurzer Read ohne Kopie");
		failure(() -> art.accept(single), "Read nach Abschluss");
		byte[] first = new byte[TagForce3Read.CHUNK_SIZE];
		first[first.length - 1] = 7;
		TagForce3Read large = new TagForce3Read("catalog.ehp", 9, first.length + 3);
		failure(() -> large.accept(single), "Abgeschnittener erster Block");
		check(large.nextOffset() == 9 && large.nextSize() == first.length, "Abbruch lässt Dateiposition unverändert");
		check(large.accept(first) == null && large.nextOffset() == 9 + first.length
			&& large.nextSize() == 3, "Nächsten Dateiblock anfordern");
		byte[] joined = large.accept(single);
		check(joined.length == first.length + 3 && joined[first.length - 1] == 7
			&& Arrays.equals(Arrays.copyOfRange(joined, first.length, joined.length), single), "Dateiblöcke zusammensetzen");
		TagForce3Read flaky = new TagForce3Read("catalog.ehp", 9, first.length + 3);
		check(flaky.canTry(100) && flaky.retry(100), "Erster I/O-Fehler bleibt wiederholbar");
		check(!flaky.canTry(349) && flaky.canTry(350) && flaky.awaitingRetry(), "Erster Backoff 250 ms");
		check(flaky.retry(350) && !flaky.canTry(849) && flaky.canTry(850), "Zweiter Backoff 500 ms");
		check(!flaky.retry(850) && !flaky.canTry(5000), "Lesefehler hat ein endliches Versuchslimit");
		TagForce3Read recovery = new TagForce3Read("catalog.ehp", 9, first.length + 3);
		recovery.retry(100);
		recovery.accept(first);
		check(!recovery.awaitingRetry() && recovery.canTry(350) && recovery.retry(350)
			&& recovery.canTry(600), "Erfolgreicher Block setzt Backoff zurück");
	}

	private static void discIdentity() {
		TagForce3Read.DiscKey before = new TagForce3Read.DiscKey("game.iso", "1.02", 1);
		check(before.equals(new TagForce3Read.DiscKey("game.iso", "1.02", 1)), "Disc-Schlüssel enthält keine RAM-Epoche");
		check(!before.equals(new TagForce3Read.DiscKey("game.iso", "1.02", 2)), "Neuer Mount derselben URI");
		check(!before.equals(new TagForce3Read.DiscKey("other.iso", "1.02", 1)), "Geänderter Disc-Pfad");
		check(!before.equals(new TagForce3Read.DiscKey("game.iso", "1.01", 1)), "Geänderte Revision");
	}

	private static void workerCompletion() {
		TagForce3Read.decode(() -> {
			TagForce3Profile.checkHash(new byte[5], "0".repeat(64));
			return true;
		}, (data, failure) -> check(data == null && failure == TagForce3Read.Failure.CONTENT, "Hashfehler ist kein I/O-Fehler"));
		TagForce3Read.decode(() -> { throw new OutOfMemoryError("Fixture"); },
			(data, failure) -> check(data == null && failure == TagForce3Read.Failure.WORKER, "Bitmap-OOM gibt Auftrag frei"));
		TagForce3Read.decode(() -> { throw new IllegalStateException("Fixture"); },
			(data, failure) -> check(failure == TagForce3Read.Failure.WORKER, "Worker-Fehler gibt Auftrag frei"));
		Error fatal = new LinkageError("Fixture");
		try {
			TagForce3Read.decode(() -> { throw fatal; },
				(data, failure) -> check(failure == TagForce3Read.Failure.WORKER, "Auftragsfreigabe auch bei fatalem Fehler"));
			throw new AssertionError("Schwerwiegender JVM-Fehler unterdrückt");
		} catch (LinkageError actual) {
			check(actual == fatal, "Schwerwiegender JVM-Fehler propagiert");
		}
	}

	private static void tree(ByteBuffer bytes, char[] chars, int lo, int hi, String path, Map<Character, String> codes) {
		if (hi == lo + 1) {
			bytes.putInt(0).putChar(chars[lo]);
			codes.put(chars[lo], path);
			return;
		}
		int node = bytes.position(), middle = (lo + hi) / 2;
		bytes.putShort((short) (node + 4)).putShort((short) 0);
		tree(bytes, chars, lo, middle, path + '0', codes);
		bytes.putShort(node + 2, (short) bytes.position());
		tree(bytes, chars, middle, hi, path + '1', codes);
	}

	private static byte[] mask(byte[] slot) {
		int state = 0x4512;
		slot[158] = 0x45; slot[159] = 0x12;
		for (int i = 160; i < slot.length; i++) {
			state = ((state * 0xc6a1 + 0xd0f) >>> 1) & 0xffff;
			slot[i] ^= (byte)(state >>> 2);
		}
		return slot;
	}

	private static ByteBuffer little(int length) { return ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN); }
	private static byte[] utf16(String s) { return s.getBytes(StandardCharsets.UTF_16LE); }

	private static void check(boolean passed, String subject) {
		if (!passed) throw new AssertionError(subject);
		checks++;
	}

	private static void failure(Runnable action, String subject) {
		try {
			action.run();
		} catch (IllegalArgumentException expected) {
			checks++;
			return;
		}
		throw new AssertionError(subject);
	}
}
