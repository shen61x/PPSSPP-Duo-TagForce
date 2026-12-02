import java.awt.image.BufferedImage;
import java.io.BufferedWriter;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Data;

/** Local disc verification and optional export. Never an Android APK input. */
public final class TagForce3Extract {
	public static void main(String[] args) throws IOException {
		if (args.length < 3 || args.length > 4) throw new IllegalArgumentException("ISO STAGED_DISC OUTPUT [de|en]");
		ImageIO.setUseCache(false);
		Path staged = Path.of(args[1]);
		Path output = Path.of(args[2]);
		TagForce3Data.Language language = args.length == 4 ? TagForce3Data.Language.fromEmulator(args[3]) : TagForce3Data.Language.DE;
		TagForce3Data.Catalog catalog = new TagForce3Data.Catalog(Files.readAllBytes(staged.resolve(language.archive)), language);
		String[] extent = Files.readString(staged.resolve("hd-extent.txt"), StandardCharsets.US_ASCII).trim().split(" ");
		long start = Long.parseLong(extent[0]);
		long size = Long.parseLong(extent[1]);
		byte[] jpegHeader;
		try (RandomAccessFile boot = new RandomAccessFile(staged.resolve("BOOT.BIN").toFile(), "r")) {
			jpegHeader = TagForce3Data.jpegHeader(read(boot, TagForce3Data.JPEG_HEADER_OFFSET, TagForce3Data.JPEG_HEADER_SIZE));
		}
		Files.createDirectories(output.resolve("art"));
		int imageCount = 0;
		String tableName = language == TagForce3Data.Language.DE ? "karten-de.tsv" : "karten-en.tsv";
		try (RandomAccessFile iso = new RandomAccessFile(args[0], "r");
				BufferedWriter table = Files.newBufferedWriter(output.resolve(tableName), StandardCharsets.UTF_8)) {
			if (start < 0 || size < TagForce3Data.ART_INDEX_SIZE || start > iso.length() - size) {
				throw new IOException("Ungültiger ISO-Bildbereich");
			}
			TagForce3Data.ArtIndex index = new TagForce3Data.ArtIndex(read(iso, start, TagForce3Data.ART_INDEX_SIZE));
			index.checkCoverage(catalog);
			table.write("id\tname\ttyp\tattribut\tlevel\tatk\tdef\tbeschreibung\n");
			for (int id : catalog.ids()) {
				TagForce3Data.Card card = catalog.card(id);
				table.write(id + "\t" + field(card.name) + "\t" + card.type + "\t" + card.attribute + "\t"
					+ value(card.level, card.monster) + "\t" + value(card.attack, card.monster) + "\t"
					+ value(card.defense, card.monster) + "\t" + field(card.description) + "\n");
				int offset = index.slotOffset(id);
				if (offset > size - index.slotSize()) throw new IOException("Bild außerhalb des Archivs");
				byte[] jpeg = TagForce3Data.jpeg(read(iso, start + offset, index.slotSize()), jpegHeader);
				BufferedImage image = ImageIO.read(new ByteArrayInputStream(jpeg));
				if (image == null || image.getWidth() != 512 || image.getHeight() != 512) {
					throw new IOException("HD-Dekodierung fehlgeschlagen für Karte " + id);
				}
				Files.write(output.resolve("art/" + id + ".jpg"), jpeg);
				imageCount++;
			}
		}
		System.out.printf("%s: %d Karteneinträge, %d lokale HD-Bilder (512×512)%n", language, catalog.ids().length, imageCount);
	}

	private static byte[] read(RandomAccessFile file, long offset, int size) throws IOException {
		byte[] result = new byte[size];
		file.seek(offset);
		file.readFully(result);
		return result;
	}

	private static String value(int number, boolean applies) {
		if (!applies) return "";
		return number < 0 ? "?" : Integer.toString(number);
	}

	private static String field(String value) {
		return value.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n");
	}
}
