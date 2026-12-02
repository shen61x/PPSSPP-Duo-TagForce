package org.ppsspp.ppsspp.savedata;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public final class TagForceSaveArchiveTest {
	private static final String SLOT = "ULES011830001";
	private static final byte[] DATA = {1, 8, 0, 3};
	private static int checks;

	public static void main(String[] args) throws IOException {
		Path root = Files.createTempDirectory("tagforce-saves-");
		Path from = root.resolve("source");
		Path to = root.resolve("target");
		Path slot = Files.createDirectories(from.resolve(SLOT));
		Files.write(slot.resolve("PARAM.SFO"), sfo(SLOT));
		Files.write(slot.resolve("ICON0.PNG"), new byte[] {1});
		Files.write(slot.resolve("DATA0"), DATA);
		Files.createDirectories(from.resolve("ULES006000001"));
		check(TagForceSaveArchive.list(from).equals(List.of(SLOT)), "Nur TF3-Slots werden angeboten");

		ByteArrayOutputStream output = new ByteArrayOutputStream();
		TagForceSaveArchive.write(from, SLOT, output);
		byte[] raw = output.toByteArray(), original = raw.clone();
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(raw))) {
			check(zip.getNextEntry().getName().startsWith(SLOT + "/"), "PPSSPP-ZIP beginnt mit dem Spielstandordner");
		}
		check(read(raw, root, to).equals(SLOT), "Export in einen neuen Memory Stick importieren");
		check(Arrays.equals(Files.readAllBytes(to.resolve(SLOT + "/DATA0")), DATA), "Inhalt unverändert");
		check(Arrays.equals(Files.readAllBytes(from.resolve(SLOT + "/DATA0")), DATA) && Arrays.equals(raw, original),
			"Original und Quell-ZIP unverändert");

		byte[] alreadyThere = {2, 2, 1};
		Files.write(to.resolve(SLOT + "/DATA0"), alreadyThere);
		try {
			read(raw, root, to);
			throw new AssertionError("Konflikt akzeptiert");
		} catch (FileAlreadyExistsException expected) {
			check(Arrays.equals(Files.readAllBytes(to.resolve(SLOT + "/DATA0")), alreadyThere), "Konflikt überschreibt nichts");
		}
		Path emptyConflict = Files.createDirectories(root.resolve("empty-conflict").resolve(SLOT));
		fail(() -> read(raw, root, emptyConflict.getParent()), "Auch vorhandener leerer Zielordner bleibt geschützt");
		try (var files = Files.list(emptyConflict)) {
			check(files.findAny().isEmpty(), "Vorhandener leerer Ordner bleibt leer");
		}
		Path tree = root.resolve("tree");
		check(read(zip("PSP/SAVEDATA/" + SLOT, SLOT, "PIC1.PNG"), root, tree).equals(SLOT), "Standard-Memory-Stick-ZIP importieren");
		Path rejected = root.resolve("rejected");
		fail(() -> read(zip(SLOT, SLOT, "../outside.bin"), root, rejected), "Traversal blockieren");
		fail(() -> read(zip(SLOT, "ULES011830002", "PIC1.PNG"), root, rejected), "SFO-Namenskonflikt blockieren");
		fail(() -> read(zip(SLOT, SLOT, "data0"), root, rejected), "Doppelte Namen ohne Beachtung der Großschreibung blockieren");
		fail(() -> read(Arrays.copyOf(raw, raw.length - 22), root, rejected), "Abgeschnittenes ZIP blockieren");
		byte[] badCrc = raw.clone();
		ByteBuffer zip = ByteBuffer.wrap(badCrc).order(ByteOrder.LITTLE_ENDIAN);
		int end = raw.length - 22;
		int centralDirectory = zip.getInt(end + 16);
		zip.putInt(centralDirectory + 16, zip.getInt(centralDirectory + 16) ^ 1);
		fail(() -> read(badCrc, root, rejected), "Ungültige Eintrags-CRC blockieren");
		fail(() -> read(zip(SLOT, SLOT, "bad\\name.bin"), root, rejected), "Ungültige Windows-Pfade blockieren");
		try (var files = Files.list(rejected)) {
			check(files.findAny().isEmpty(), "Fehlgeschlagene Importe veröffentlichen keinen Ordner");
		}
		try (var files = Files.list(root)) {
			check(files.noneMatch(p -> p.getFileName().toString().startsWith(".tf3-import-")
				|| p.getFileName().toString().startsWith("tf3-save-")), "Temporäre Importdaten aufgeräumt");
		}

		if (args.length == 1) {
			Path real = Path.of(args[0]);
			ByteArrayOutputStream gameSave = new ByteArrayOutputStream();
			TagForceSaveArchive.write(real, SLOT, gameSave);
			Path imported = root.resolve("real");
			check(read(gameSave.toByteArray(), root, imported).equals(SLOT), "Lokaler PSP-Testspielstand importiert");
			try (var originals = Files.list(real.resolve(SLOT))) {
				for (Path file : originals.toList()) {
					check(Files.mismatch(file, imported.resolve(SLOT).resolve(file.getFileName())) == -1,
						"PSP-Datei bytegenau übertragen");
				}
			}
		}
		System.out.println(checks + " Spielstand-Prüfungen bestanden");
	}

	private static String read(byte[] zip, Path scratch, Path savedata) throws IOException {
		return TagForceSaveArchive.read(new ByteArrayInputStream(zip), scratch, savedata);
	}

	private static byte[] zip(String prefix, String sfoSlot, String extra) throws IOException {
		ByteArrayOutputStream buffer = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(buffer)) {
			entry(zip, prefix + "/PARAM.SFO", sfo(sfoSlot));
			entry(zip, prefix + "/DATA0", DATA);
			entry(zip, prefix + "/ICON0.PNG", new byte[] {1});
			entry(zip, prefix + "/" + extra, new byte[] {1});
		}
		return buffer.toByteArray();
	}

	private static void entry(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
		zip.putNextEntry(new ZipEntry(name));
		zip.write(bytes);
		zip.closeEntry();
	}

	private static byte[] sfo(String slot) {
		byte[] key = "SAVEDATA_DIRECTORY\0".getBytes(StandardCharsets.US_ASCII);
		byte[] value = (slot + "\0").getBytes(StandardCharsets.US_ASCII);
		ByteBuffer bytes = ByteBuffer.allocate(36 + key.length + value.length).order(ByteOrder.LITTLE_ENDIAN);
		return bytes.putInt(0x46535000).putInt(0x101).putInt(36).putInt(36 + key.length).putInt(1)
			.putShort((short) 0).putShort((short) 0x204).putInt(value.length).putInt(value.length).putInt(0)
			.put(key).put(value).array();
	}

	private interface CheckedAction { void run() throws IOException; }

	private static void fail(CheckedAction action, String subject) throws IOException {
		try {
			action.run();
		} catch (IOException expected) {
			checks++;
			return;
		}
		throw new AssertionError(subject);
	}

	private static void check(boolean passed, String subject) {
		if (!passed) throw new AssertionError(subject);
		checks++;
	}
}
