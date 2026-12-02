package org.ppsspp.ppsspp.duo.games.tagforce;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;

/**
 * Lab helper for separate test states only: applies a TagForce3Save edit to a RAM dump and prints
 * "ADDRESS HEX" for tools/tf3_lab.py's poke command, so the emulator runs exactly the app's result.
 * Usage: TagForce3SaveLab DISC_DIR RAM_DUMP fill1|fill3|lift|restore|dpmax|friendall|boosters|deck RECIPE
 * (deck: two lines, first the cards the recipe lacks, then the current deck record).
 */
public final class TagForce3SaveLab {
	public static void main(String[] args) throws Exception {
		Path disc = Path.of(args[0]);
		byte[] ram = Files.readAllBytes(Path.of(args[1]));
		byte[] boot = Files.readAllBytes(disc.resolve("BOOT.BIN"));
		int[] ids = TagForce3Save.checkIds(new TagForce3Data.Catalog(Files.readAllBytes(disc.resolve("cardinfo_ger.ehp"))).ids());
		Map<Integer, Integer> list = TagForce3Save.banlist(Arrays.copyOfRange(boot, TagForce3Save.BANLIST_OFFSET,
			TagForce3Save.BANLIST_OFFSET + TagForce3Save.BANLIST_SIZE), ids);
		ByteBuffer data = ByteBuffer.wrap(ram).order(ByteOrder.LITTLE_ENDIAN);
		int base = 0x08804000 + TagForce3Save.BASE + 4 * data.getInt(0x00804000 + TagForce3Save.INDEX);
		int cards = base + TagForce3Save.CARDS - 0x08000000;
		byte[] records = Arrays.copyOfRange(ram, cards, cards + TagForce3Save.CARD_BYTES);
		int address;
		byte[] result;
		switch (args[2]) {
			case "fill1" -> { address = base + TagForce3Save.CARDS; result = TagForce3Save.fill(records, ids, list, 1); }
			case "fill3" -> { address = base + TagForce3Save.CARDS; result = TagForce3Save.fill(records, ids, list, 3); }
			case "lift" -> { address = base + TagForce3Save.CARDS; result = TagForce3Save.applyList(records, ids, list, true); }
			case "restore" -> { address = base + TagForce3Save.CARDS; result = TagForce3Save.applyList(records, ids, list, false); }
			case "dpmax" -> { address = base + TagForce3Save.DP; result = TagForce3Save.dpBytes(TagForce3Save.MAX_DP); }
			case "friendall" -> {
				int at = base + TagForce3Save.FRIENDS - 0x08000000;
				byte[] block = Arrays.copyOfRange(ram, at, at + TagForce3Save.FRIEND_BYTES);
				int c = base + TagForce3Save.CHAPTER - 0x08000000;
				int cap = TagForce3Save.friendshipCap(Arrays.copyOfRange(ram, c, c + TagForce3Save.CHAPTER_SIZE));
				System.err.println("Kapitelgrenze " + cap);
				address = base + TagForce3Save.FRIENDS;
				result = TagForce3Save.raiseFriendship(block, null, cap);
			}
			case "boosters" -> {
				int at = base + TagForce3Save.BOOSTERS - 0x08000000;
				byte[] packs = Arrays.copyOfRange(ram, at, at + TagForce3Save.BOOSTER_BYTES);
				System.err.println("Im Sortiment vorher " + TagForce3Save.boostersOnSale(packs));
				address = base + TagForce3Save.BOOSTERS;
				result = TagForce3Save.unlockBoosters(packs);
			}
			case "deck" -> {
				// The app's takeover: the cards the recipe lacks, then user recipes and current deck in one write.
				TagForce3Decks.Database database = TagForce3Decks.parse(boot);
				TagForce3Decks.Deck deck = database.recipes[Integer.parseInt(args[3])];
				TagForce3Decks.Plan plan = TagForce3Decks.plan(deck, records, ids, list);
				if (plan.problem != TagForce3Decks.Problem.NONE) throw new IllegalArgumentException(plan.problem.name());
				String name = database.deckName(TagForce3Data.Language.DE, deck);
				System.err.println(name + ": " + deck.main.length + "/" + deck.extra.length + "/" + deck.side.length
					+ ", vorhanden " + plan.owned + ", fehlend " + plan.lacking + ", Bannliste " + plan.banned + ", nicht verfügbar " + plan.unavailable);
				byte[] cardsAfter = TagForce3Save.ensure(records, ids, list, plan.needed);
				StringBuilder first = new StringBuilder();
				for (byte b : cardsAfter) first.append(String.format("%02x", b & 255));
				System.out.println("0x" + Integer.toHexString(base + TagForce3Save.CARDS) + " " + first);
				int own = base + TagForce3Decks.OWN_READ - 0x08000000;
				byte[] before = Arrays.copyOfRange(ram, own, own + TagForce3Decks.OWN_READ_SIZE);
				TagForce3Decks.Backup backup = TagForce3Decks.backupSlot(before);
				System.err.println("Sicherung: Platz " + backup.slot + (backup.existing ? " (schon vorhanden)" : ""));
				address = base + TagForce3Decks.OWN_READ;
				result = TagForce3Decks.takeover(before, deck, name, backup, new int[] {2026, 12, 2, 12, 0, 0});
			}
			default -> throw new IllegalArgumentException(args[2]);
		}
		StringBuilder hex = new StringBuilder();
		for (byte b : result) hex.append(String.format("%02x", b & 255));
		System.err.println("Basis " + Integer.toHexString(base) + ", Bestand " + TagForce3Save.owned(records, ids, list)
			+ " -> " + (result.length == records.length ? TagForce3Save.owned(result, ids, list) : -1)
			+ ", Liste " + TagForce3Save.listState(records, ids, list));
		System.out.println("0x" + Integer.toHexString(address) + " " + hex);
	}
}
