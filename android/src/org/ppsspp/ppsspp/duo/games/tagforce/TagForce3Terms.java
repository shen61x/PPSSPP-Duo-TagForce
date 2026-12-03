// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

/**
 * Card terminology for the Android-free catalog reader, one row per TagForce3Data.Language (EN, DE, FR,
 * IT, ES). English and German follow Konami's TCG terms. French, Italian and Spanish use the game's
 * own words from DLG_Text_<F/I/S>.bin of each card archive (races 501-522, attributes 531-537, spell and
 * trap 540/541, monster kinds 551-563, spell and trap kinds 571-576) in the game's "word/word" form;
 * TagForce3Test compares every one of them with the disc. "Normal" for normal monsters has no entry
 * there; it is the word of that language's card texts ("Monstre Normal", "Mostro Normale", "Monstruo
 * Normal").
 */
final class TagForce3Terms {
	private static final String[][] ATTRIBUTES = {
		{"", "LIGHT", "DARK", "WATER", "FIRE", "EARTH", "WIND", "DIVINE"},
		{"", "LICHT", "FINSTERNIS", "WASSER", "FEUER", "ERDE", "WIND", "GÖTTLICH"},
		{"", "LUMIÈRE", "TÉNÈBRES", "EAU", "FEU", "TERRE", "VENT", "DIVIN"},
		{"", "LUCE", "OSCURITÀ", "ACQUA", "FUOCO", "TERRA", "VENTO", "DIVINITÀ"},
		{"", "LUZ", "OSCURIDAD", "AGUA", "FUEGO", "TIERRA", "VIENTO", "DIVINA"},
	};
	private static final String[][] RACES = {
		{"", "Dragon", "Zombie", "Fiend", "Pyro", "Sea Serpent", "Rock", "Machine", "Fish", "Dinosaur",
			"Insect", "Beast", "Beast-Warrior", "Plant", "Aqua", "Warrior", "Winged Beast", "Fairy",
			"Spellcaster", "Thunder", "Reptile", "Psychic", "Divine-Beast"},
		{"", "Drache", "Zombie", "Unterweltler", "Pyro", "Seeschlange", "Fels", "Maschine", "Fisch",
			"Dinosaurier", "Insekt", "Ungeheuer", "Ungeheuer-Krieger", "Pflanze", "Aqua", "Krieger",
			"Geflügeltes Ungeheuer", "Fee", "Hexer", "Donner", "Reptil", "Psi", "Göttliches Ungeheuer"},
		{"", "Dragon", "Zombie", "Démon", "Pyro", "Serpent de Mer", "Rocher", "Machine", "Poisson",
			"Dinosaure", "Insecte", "Bête", "Bête-Guerrier", "Plante", "Aqua", "Guerrier", "Bête Ailée",
			"Elfe", "Magicien", "Tonnerre", "Reptile", "Psychique", "Bête-Divine"},
		{"", "Drago", "Zombie", "Demone", "Pyro", "Serpente Marino", "Roccia", "Macchina", "Pesce",
			"Dinosauro", "Insetto", "Bestia", "Guerriero-Bestia", "Pianta", "Acqua", "Guerriero", "Bestia Alata",
			"Fata", "Incantatore", "Tuono", "Rettile", "Psichico", "Bestia-Divinità"},
		{"", "Dragón", "Zombi", "Demonio", "Piro", "Serpiente Marina", "Roca", "Máquina", "Pez",
			"Dinosaurio", "Insecto", "Bestia", "Guerrero Bestia", "Planta", "Aqua", "Guerrero", "Bestia Alada",
			"Hada", "Lanzador de Conjuros", "Trueno", "Reptil", "Psíquico", "Bestia Divina"},
	};
	/**
	 * Monster kinds 0-16 (see kindIndex), then spell 17-22 and trap 23-25. An empty kind shows the race
	 * alone (the game's three Egyptian gods are race and kind "Divine-Beast").
	 */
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
		{"Monstre", "Normal", "Effet", "Fusion", "Fusion / Effet", "Rituel",
			"Rituel / Effet", "Toon", "Spirit", "Union", "Gémeau", "Jeton", "",
			"Syntoniseur", "Syntoniseur / Effet", "Synchro", "Synchro / Effet",
			"Carte Magie", "Magie / Jeu-Rapide", "Magie / Terrain", "Magie / Rituel", "Magie / Équipement",
			"Magie / Continu", "Carte Piège", "Piège / Contre", "Piège / Continu"},
		{"Mostro", "Normale", "Effetto", "Fusione", "Fusione / Effetto", "Rituale",
			"Rituale / Effetto", "Toon", "Spirit", "Union", "Gemelli", "Segna", "",
			"Tuner", "Tuner / Effetto", "Synchro", "Synchro / Effetto",
			"Carta Magia", "Magia / Rapida", "Magia / Terreno", "Magia / Rituale", "Magia / Equipaggiamento",
			"Magia / Continuata", "Carta Trappola", "Trappola / Contro", "Trappola / Continuata"},
		{"Monstruo", "Normal", "Efecto", "Fusión", "Fusión / Efecto", "Ritual",
			"Ritual / Efecto", "Toon", "Spirit", "Union", "Géminis", "Ficha", "",
			"Cantante", "Cantante / Efecto", "Sincronía", "Sincronía / Efecto",
			"Carta Mágica", "Mágica / Juego Rápido", "Mágica / Campo", "Mágica / Ritual", "Mágica / Equipo",
			"Mágica / Continua", "Carta de Trampa", "Trampa / Contraefecto", "Trampa / Continua"},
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

	/** Number of term rows and of kind names, and one kind name (KINDS index), for the tests. */
	static int languages() { return RACES.length; }
	static int kinds() { return KINDS[0].length; }
	static String kind(TagForce3Data.Language language, int index) { return KINDS[language.ordinal()][index]; }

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
		String kindName = names[kindIndex(kind)];
		String raceName = RACES[language.ordinal()][raceIndex(race)];
		return raceName.isEmpty() ? kindName : kindName.isEmpty() ? raceName : raceName + " / " + kindName;
	}
}
