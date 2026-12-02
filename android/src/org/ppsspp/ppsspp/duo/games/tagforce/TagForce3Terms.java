// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

/** Card terminology for the Android-free catalog reader. */
final class TagForce3Terms {
	private static final String[][] ATTRIBUTES = {
		{"", "LIGHT", "DARK", "WATER", "FIRE", "EARTH", "WIND", "DIVINE"},
		{"", "LICHT", "FINSTERNIS", "WASSER", "FEUER", "ERDE", "WIND", "GÖTTLICH"},
	};
	private static final String[][] RACES = {
		{"", "Dragon", "Zombie", "Fiend", "Pyro", "Sea Serpent", "Rock", "Machine", "Fish", "Dinosaur",
			"Insect", "Beast", "Beast-Warrior", "Plant", "Aqua", "Warrior", "Winged Beast", "Fairy",
			"Spellcaster", "Thunder", "Reptile", "Psychic", "Divine-Beast"},
		{"", "Drache", "Zombie", "Unterweltler", "Pyro", "Seeschlange", "Fels", "Maschine", "Fisch",
			"Dinosaurier", "Insekt", "Ungeheuer", "Ungeheuer-Krieger", "Pflanze", "Aqua", "Krieger",
			"Geflügeltes Ungeheuer", "Fee", "Hexer", "Donner", "Reptil", "Psi", "Göttliches Ungeheuer"},
	};
	private static final String[][] KINDS = {
		{"Monster", "Normal Monster", "Effect Monster", "Fusion", "Fusion / Effect", "Ritual",
			"Ritual / Effect", "Toon", "Spirit", "Union", "Gemini", "Token", "Divine-Beast",
			"Tuner", "Tuner / Effect", "Synchro", "Synchro / Effect",
			"Spell Card", "Quick-Play Spell", "Field Spell", "Ritual Spell", "Equip Spell", "Continuous Spell",
			"Trap Card", "Counter Trap", "Continuous Trap"},
		{"Monster", "Normales Monster", "Effektmonster", "Fusion", "Fusion / Effekt", "Ritual",
			"Ritual / Effekt", "Toon", "Spirit", "Union", "Zwilling", "Spielmarke", "Götterkarte",
			"Empfänger", "Empfänger / Effekt", "Synchro", "Synchro / Effekt",
			"Zauberkarte", "Schnellzauberkarte", "Spielfeldzauberkarte", "Ritualzauberkarte", "Ausrüstungszauberkarte",
			"Permanente Zauberkarte", "Fallenkarte", "Konterfalle", "Permanente Falle"},
	};

	private TagForce3Terms() {}


	static String attribute(TagForce3Data.Language language, int id) {
		return id < ATTRIBUTES[0].length ? ATTRIBUTES[language.ordinal()][id] : "";
	}

	static int raceIndex(int race) {
		return race % 2 == 0 && race / 2 < RACES[0].length ? race / 2 : 0;
	}

	/** Index into KINDS for a monster kind code: 3/4 fusion, 5/6 ritual, 15/16 synchro. */
	static int kindIndex(int kind) {
		return switch (kind) {
			case 1, 3, 5, 7, 9, 11, 13, 15, 17, 19, 21, 23 -> (kind + 1) / 2;
			case 31, 33, 35, 37 -> (kind - 31) / 2 + 13;
			default -> 0;
		};
	}

	static String race(TagForce3Data.Language language, int index) {
		return index > 0 && index < RACES[0].length ? RACES[language.ordinal()][index] : "";
	}

	static String type(TagForce3Data.Language language, int attribute, int kind, int race, int subtype) {
		String[] names = KINDS[language.ordinal()];
		boolean variant = (race & 1) != 0;
		if (attribute == 8) {
			return names[switch (subtype) {
				case 1 -> 18;
				case 2 -> variant ? 20 : 19;
				case 3 -> 21;
				default -> variant ? 22 : 17;
			}];
		}
		if (attribute == 9) return names[subtype == 1 ? 24 : variant ? 25 : 23];
		int kindIndex = kindIndex(kind);
		String raceName = RACES[language.ordinal()][raceIndex(race)];
		return raceName.isEmpty() ? names[kindIndex] : raceName + " / " + names[kindIndex];
	}
}
