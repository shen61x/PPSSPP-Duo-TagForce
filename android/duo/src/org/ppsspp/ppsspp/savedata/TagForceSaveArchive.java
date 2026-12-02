// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.savedata;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Read and write one TF3 in-game save using the standard PPSSPP Savedata ZIP layout. */
public final class TagForceSaveArchive {
	private static final long MAX_DATA = 64L * 1024 * 1024;
	private static final int MAX_ENTRIES = 128;
	private static final int MAX_SFO = 64 * 1024;
	private static final String STICK_PREFIX = "PSP/SAVEDATA/";

	private TagForceSaveArchive() {}

	public static boolean isSlot(String name) {
		return name.matches("ULES01183[A-Z0-9_]{0,23}");
	}

	public static List<String> list(Path savedata) throws IOException {
		List<String> result = new ArrayList<>();
		if (!Files.isDirectory(savedata, LinkOption.NOFOLLOW_LINKS)) return result;
		try (DirectoryStream<Path> entries = Files.newDirectoryStream(savedata)) {
			for (Path path : entries) {
				String name = path.getFileName().toString();
				if (isSlot(name) && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) result.add(name);
			}
		}
		Collections.sort(result);
		return result;
	}

	public static void write(Path savedata, String slot, OutputStream document) throws IOException {
		if (!isSlot(slot)) throw invalid("Ungültiger Spielstandordner");
		Path source = savedata.resolve(slot);
		if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) throw invalid("Spielstandordner fehlt");
		validateSlot(source, slot);
		try (ZipOutputStream zip = new ZipOutputStream(document);
				DirectoryStream<Path> entries = Files.newDirectoryStream(source)) {
			long remaining = MAX_DATA;
			int count = 0;
			Set<String> names = new HashSet<>();
			for (Path path : entries) {
				String name = path.getFileName().toString();
				if (++count > MAX_ENTRIES || !validFile(name) || !names.add(name.toUpperCase(Locale.ROOT))
						|| !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw invalid("Ungültige Spielstanddatei");
				zip.putNextEntry(new ZipEntry(slot + "/" + name));
				try (InputStream file = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
					remaining -= copy(file, zip, remaining, null);
				}
				zip.closeEntry();
			}
		}
	}

	public static String read(InputStream document, Path scratch, Path savedata) throws IOException {
		Path zipPath = Files.createTempFile(scratch, "tf3-save-", ".zip");
		try {
			try (OutputStream copy = Files.newOutputStream(zipPath)) {
				copy(document, copy, MAX_DATA + MAX_ENTRIES * 1024L, null);
			}
			Files.createDirectories(savedata);
			if (!Files.isDirectory(savedata, LinkOption.NOFOLLOW_LINKS)) throw invalid("Spielstandordner ist ungültig");
			Path stage = Files.createTempDirectory(savedata.getParent(), ".tf3-import-");
			try {
				String slot = extract(zipPath, stage);
				validateSlot(stage, slot);
				// Both paths are on the internal Memory Stick. The move publishes the completed
				// directory and uses the default no-replace behavior.
				Path target = savedata.resolve(slot);
				Files.move(stage, target);
				return slot;
			} finally {
				if (Files.exists(stage, LinkOption.NOFOLLOW_LINKS)) {
					try (DirectoryStream<Path> entries = Files.newDirectoryStream(stage)) {
						for (Path path : entries) Files.deleteIfExists(path);
					}
					Files.deleteIfExists(stage);
				}
			}
		} finally {
			Files.deleteIfExists(zipPath);
		}
	}

	private static String extract(Path zipPath, Path stage) throws IOException {
		String slot = null;
		int count = 0;
		long remaining = MAX_DATA;
		Set<String> names = new HashSet<>();
		try (ZipFile zip = new ZipFile(zipPath.toFile())) {
			for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements();) {
				ZipEntry entry = entries.nextElement();
				if (++count > MAX_ENTRIES) throw invalid("Zu viele Einträge");
				String name = entry.getName();
				if (entry.isDirectory() && (name.equals("PSP/") || name.equals(STICK_PREFIX))) continue;
				if (name.startsWith(STICK_PREFIX)) name = name.substring(STICK_PREFIX.length());
				int slash = name.indexOf('/');
				if (slash < 0 || !isSlot(name.substring(0, slash))) throw invalid("Kein TF3-Spielstandordner");
				String current = name.substring(0, slash);
				if (slot != null && !slot.equals(current)) throw invalid("Bitte einen Spielstand pro ZIP auswählen");
				slot = current;
				name = name.substring(slash + 1);
				if (entry.isDirectory() && name.isEmpty()) continue;
				if (!validFile(name) || !names.add(name.toUpperCase(Locale.ROOT))) throw invalid("Ungültiger oder doppelter Dateiname");
				if (entry.getSize() < 0 || entry.getSize() > remaining
						|| (name.equals("PARAM.SFO") && entry.getSize() > MAX_SFO)) throw invalid("Spielstanddatei zu groß");
				CRC32 crc = new CRC32();
				try (InputStream input = zip.getInputStream(entry);
						OutputStream output = Files.newOutputStream(stage.resolve(name), java.nio.file.StandardOpenOption.CREATE_NEW,
							java.nio.file.StandardOpenOption.WRITE)) {
					long size = copy(input, output, entry.getSize(), crc);
					if (size != entry.getSize() || crc.getValue() != entry.getCrc()) throw invalid("Beschädigte ZIP-Datei");
					remaining -= size;
				}
			}
		}
		if (slot == null) throw invalid("ZIP enthält keinen Spielstand");
		return slot;
	}

	private static void validateSlot(Path directory, String slot) throws IOException {
		Path sfo = directory.resolve("PARAM.SFO");
		if (!regular(directory.resolve("ICON0.PNG")) || !regular(directory.resolve("DATA0")) || !regular(sfo)
				|| Files.size(sfo) > MAX_SFO) throw invalid("Unvollständiger Tag-Force-3-Spielstand");
		byte[] bytes = Files.readAllBytes(sfo);
		ByteBuffer data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
		if (bytes.length < 20 || data.getInt(0) != 0x46535000) throw invalid("Ungültige PARAM.SFO");
		int keys = data.getInt(8), values = data.getInt(12), count = data.getInt(16);
		if (count < 1 || count > 256 || keys < 20 + count * 16 || values < keys || values > bytes.length) {
			throw invalid("Ungültige PARAM.SFO-Tabelle");
		}
		boolean matched = false;
		for (int i = 0; i < count; i++) {
			int entry = 20 + i * 16;
			int key = keys + Short.toUnsignedInt(data.getShort(entry));
			if (key >= values) throw invalid("Ungültiger PARAM.SFO-Schlüssel");
			int end = key;
			while (end < values && bytes[end] != 0) end++;
			if (end == values) throw invalid("Ungültiger PARAM.SFO-Schlüssel");
			if (!new String(bytes, key, end - key, StandardCharsets.US_ASCII).equals("SAVEDATA_DIRECTORY")) continue;
			int length = data.getInt(entry + 4), offset = data.getInt(entry + 12);
			if (matched || length < 1 || offset < 0 || offset > bytes.length - values
					|| length > bytes.length - values - offset) throw invalid("Ungültiges Spielstandverzeichnis");
			int start = values + offset;
			int terminator = start;
			while (terminator < start + length && bytes[terminator] != 0) terminator++;
			if (terminator == start + length
					|| !new String(bytes, start, terminator - start, StandardCharsets.US_ASCII).equals(slot)) {
				throw invalid("PARAM.SFO gehört zu einem anderen Spielstandordner");
			}
			matched = true;
		}
		if (!matched) throw invalid("PARAM.SFO enthält keinen Spielstandordner");
	}

	private static boolean regular(Path path) {
		return Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS);
	}

	private static boolean validFile(String name) {
		return name.matches("[A-Za-z0-9_.-]{1,64}") && !name.equals(".") && !name.equals("..");
	}

	private static long copy(InputStream from, OutputStream to, long limit, CRC32 crc) throws IOException {
		byte[] buffer = new byte[32768];
		long total = 0;
		for (int read; (read = from.read(buffer)) != -1;) {
			if (read > limit - total) throw invalid("Spielstandarchiv zu groß");
			if (crc != null) crc.update(buffer, 0, read);
			to.write(buffer, 0, read);
			total += read;
		}
		return total;
	}

	static final class InvalidSaveException extends IOException {
		private static final long serialVersionUID = 1L;
		InvalidSaveException(String reason) { super(reason); }
	}

	private static IOException invalid(String reason) { return new InvalidSaveException(reason); }
}
