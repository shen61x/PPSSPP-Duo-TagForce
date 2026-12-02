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
		if (args.length == 1) bilingual(Path.of(args[0]));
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
	}

	private static void bilingual(Path disc) throws IOException {
		TagForce3Data.Catalog[] catalogs = new TagForce3Data.Catalog[2];
		for (var language : TagForce3Data.Language.values()) {
			byte[] bytes = Files.readAllBytes(disc.resolve(language.archive));
			TagForce3Profile.checkHash(bytes, language.hash);
			var catalog = new TagForce3Data.Catalog(bytes, language);
			int[] ids = catalog.ids();
			check(ids.length == 3553 && Arrays.stream(ids).mapToObj(catalog::card)
				.allMatch(c -> !c.name.isBlank() && !c.description.isBlank()), language + " vollständiger Kartenkatalog");
			catalogs[language.ordinal()] = catalog;
		}
		check(Arrays.equals(catalogs[0].ids(), catalogs[1].ids()), "Identische IDs in deutscher und englischer ISO-Tabelle");
		check(catalogs[0].card(4007).name.equals("Blue-Eyes White Dragon") &&
			catalogs[1].card(4007).name.equals("Blauäugiger w. Drache"), "Sprachabhängige ISO-Titel");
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
