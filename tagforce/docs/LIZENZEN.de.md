# Lizenzen und Herkunft

Stand 29. November 2026. Erfasst ist die Herkunft der untersuchten Quellen und des geplanten Softwarebestands. Die Inventarliste einer späteren APK richtet sich nach den tatsächlich einkompilierten und mitgelieferten Komponenten.

| Bestandteil | Befund im geprüften Stand | Konsequenz für TagForce-Duo |
|---|---|---|
| PPSSPP, Henrik Rydgård und Mitwirkende | GPL Version 2 oder später laut README und Quellköpfen. `LICENSE.TXT` enthält unter anderem gesonderte PSPSDK-Hinweise. | Beim Fork Copyright-Hinweise und anwendbare Lizenztexte erhalten. Für veröffentlichte Binärdateien die vollständigen zugehörigen Quellen nach den einschlägigen Bedingungen verfügbar machen. |
| PPSSPP-Duo, Mateusz Kafłowski und Mitwirkende | Projekt-README nennt GPL Version 2 oder später. `LICENSE.TXT` ist in beiden geprüften PPSSPP-Ständen bytegleich. Duo gehört als eigene Quelle in die Credits. | Geplanter Ausgangspunkt für den Emulator. Eigene Änderungen und Build-Konfiguration gehören in die zugehörige Quelle. Drittbestandteile und Submodule anhand des Build-Graphen prüfen. |
| PokéDaisy, Lidor Itzhari und Mitwirkende | `LICENSE` enthält GPLv3. `NOTICE` legt Version 3 fest und fordert nach § 7(b) eine Namensnennung für Weitergabe des Programms oder darauf aufbauender Werke. | Für den Entwurf dienen Verhalten und Architektur als Vorlage. Bei einer späteren Codeübernahme die Lizenz des jeweiligen Teils prüfen. Bei Einbindung von GPLv3-PokéDaisy-Code wäre GPLv3 für die Kombination aus GPL-2.0-or-later-Code und GPLv3-Code die kompatible Wahl, vorbehaltlich der konkreten Drittbestandteile. Die geforderte Namensnennung bleibt erhalten. |
| `ygotfToolkit` | Öffentliche Formatdokumentation und Quellansicht. Die geprüfte GitHub-Metadatenantwort nennt keine Lizenz und die Dateiliste enthält keine `LICENSE`. | Technische Formatbefunde belegen. Toolkit-Code bleibt außerhalb des Entwicklungsbaums, solange keine für die Übernahme belegte Lizenz oder Erlaubnis vorliegt. |

[PPSSPP-Lizenzdatei](https://github.com/hrydgard/ppsspp/blob/b00192d54b76f5a984e58c927fa243a8ab8af5d7/LICENSE.TXT) · [Duo-Lizenzhinweis](https://github.com/mkaflowski/PPSSPP-Duo/blob/341cf6d64500a5df196d8c36a9f7b8f29e4f7798/README.md#license) · [PokéDaisy-Archiv mit `LICENSE` und `NOTICE`](https://pokedaisy.com/releases/v1.6.2.2/) · [Toolkit-Quellstand](https://github.com/eireetm/ygotfToolkit/tree/1f8734273df7f955ee2380319d62ed1ddc06b56f) · [GNU-FAQ zur GPL-Kompatibilität](https://www.gnu.org/licenses/gpl-faq.html#v2v3Compatibility)

Die exakte PokéDaisy-Namensnennung laut Quellarchiv ist `Based on PokeDaisy by Lidor Itzhari - https://github.com/lidor30/pokedaisy`. Bei entsprechender Weitergabe verlangt `NOTICE` diese Nennung im mitgelieferten NOTICE, im README oder gleichwertiger Dokumentation und in den angezeigten Credits beziehungsweise Rechtshinweisen. Das Archiv beschreibt außerdem gesonderte Bedingungen etwa für mGBA (MPL 2.0), melonDS (GPLv3), DSperate (GPL-3.0-or-later), BananaDS (GPL-3.0-or-later), rcheevos (MIT), Bibliotheken und Fonts. Diese Komponenten sind für den geplanten Duo-basierten Begleiter nicht vorgesehen. [PokéDaisy-Quellarchiv](https://pokedaisy.com/releases/v1.6.2.2/) · [GPLv3, Abschnitt 7](https://www.gnu.org/licenses/gpl-3.0.html#section7)

## Spielinhalte und Marken

- Die Emulatorlizenz umfasst dessen Software. Für Spielcode, Musik, Kartenillustrationen, Texte und Grafiken aus dem Spiel gelten eigene Rechte. Das Projekt verteilt keine PSP-ISOs, PSP-Spieldateien, Original-Saves, Speicherabbilder oder daraus entnommenen Kartenbestände.
- Die App liest die Grafik und den deutschen Spieltext für ihre lokale Anzeige aus der vom Nutzer bereitgestellten eigenen ISO. Für Entwicklung und Tests bleiben solche Inhalte im lokalen Arbeitsbereich. APK, Test-Fixtures und öffentliche Dokumentation verwenden bei Bedarf eigenständige Platzhalter.
- GX-Design (0.6.0): keine neuen Fremd-Assets. Rahmen, Verläufe und Lichteffekte sind eigener Zeichencode (GPL-2.0-or-later), Schriften sind Android-Systemschriften. Das Jaden-Bild im Hauptmenü wird wie die Kartenrückseiten zur Laufzeit von der eigenen ISO gelesen (`title_menu/title_menu_e.ehp`, `main_title00018.gim`; Kartenrückseite `database/cardalbum.ehp`, `dmy_card00.gim`), nur im Arbeitsspeicher gehalten und nicht mitgeliefert. Aus der Designvorlage wurden keine Pixel übernommen (Figur, Logo und Gebäude sind geschützt); Vorschauen mit Disc-Grafik werden nicht veröffentlicht.
- Konamis deutsche TCG-Datenbank kann bei einer manuellen Namensprüfung als Referenz dienen. Die Anzeige einer Karte auf der Website liefert keine Freigabe zur Extraktion oder Weiterverteilung. Moderne TCG-Texte können vom PSP-Spielstand der Kartenregeln abweichen. Community-Texturpakete und heutige Kataloge sind keine Standarddatenquelle.
- Yu-Gi-Oh!, Tag Force, PSP, AYN Thor und PokéDaisy dienen in der Projektdokumentation der Beschreibung von Spiel, Herkunft und Zielgerät. Die separate Testinstallation verwendet eine eigene App-ID. Sie behält die PPSSPP-Duo-Beschriftung und das PPSSPP-Symbol aus der GPL-Quellbasis.

[Offizielle deutsche Yu-Gi-Oh!-Kartendatenbank](https://www.db.yugioh-card.com/yugiohdb/?request_locale=de) · [KONAMI zu GX Tag Force 3](https://www.konami.com/games/eu/de/topics/19312/)

## Vor einer APK-Veröffentlichung

Die vorgesehene Lizenzbasis bleibt im Entwurf GPL-2.0-or-later wie bei Duo. Der konkrete Release braucht ein Inventar der tatsächlich enthaltenen Abhängigkeiten, Assets und Lizenzhinweise. Zum veröffentlichten Paket gehören der dazu passende Source-Stand einschließlich eigener Änderungen, relevanter Submodule und Build-Skripte sowie die erforderlichen Copyright- und Lizenzhinweise. Prüfung und Paketierung schließen Original- und extrahierte Spielinhalte, persönliche Daten und Signierschlüssel aus. [GNU-FAQ zur Bereitstellung von Quellen](https://www.gnu.org/licenses/gpl-faq.html#SourceAndBinaryOnDifferentSites)

## Implementierung

Der Entwicklungsbaum `emulator/` enthält den PPSSPP-Duo-Ausgangscode und den neuen, GPL-2.0-or-later gekennzeichneten Java-Code. Das Spielprofil verwendet lokal ermittelte Adressen, Werte und Prüfsummen. Parser und Oberfläche wurden für die Duo-Integration eigenständig geschrieben. PokéDaisy und `ygotfToolkit` dienten als Referenzen. Die beiden Patches enthalten Quellcode, Build-Konfiguration und ein eigenes App-Symbol. Die Test-App liest die lokale ISO erst zur Laufzeit. ISO, Export, Libretro-Testkern, RAM-Abbilder und lokale Spielstände liegen separat im Arbeitsbereich.

### Herkunft der Formatlogik

- `ygotfToolkit/FORMATS.md` Abschnitt **1. EHP archive** beschreibt Verzeichnisstruktur sowie Namen und Datenbereiche der Archivmitglieder.
- Abschnitt **3. Card picture archives**, insbesondere **3a. cardj**, beschreibt den Bildindex, die Sektoren, die Alternativmotivliste, den gemeinsamen Maskierungs-/JPEG-Header und Konstanten. Header-Offset und JPEG-Auflösung sind an der eigenen EU-Disc geprüft.
- Abschnitt **4. Card database** dokumentiert die Tabellen `CARD_Indx`, `CARD_Name`, `CARD_Huff`, `CARD_Desc`, `DICT`, `CARD_Prop` und `CARD_IntID`. Zuordnung, UTF-16LE, Textverweise und Eigenschaftsbits wurden an der deutschen Ausgabe überprüft.
- Abschnitt **5b. Forbidden / Limited list** und **10. Save data** (für TF6) gaben Hinweise auf Kartendatensätze im Spielstand und eine Liste in der Hauptdatei. Für die EU-Ausgabe von TF3 wurden Lage, Feldbedeutung und Liste in eigenen Testläufen und am eigenen `BOOT.BIN` ermittelt. Patches für Programmcode aus dem Toolkit werden nicht verwendet.
- Die Java-Implementierung wurde aus den Formatbefunden und eigenen Leseproben geschrieben. Toolkit-Quellcode wurde weder übernommen noch übersetzt. Die neuen Java-Dateien nennen TagForce-Duo contributors und behalten `GPL-2.0-or-later`. Vorbestehende PPSSPP-Duo- und PPSSPP-Urheberhinweise bleiben in deren Dateien erhalten. [Formatdokumentation am geprüften Commit](https://github.com/eireetm/ygotfToolkit/blob/1f8734273df7f955ee2380319d62ed1ddc06b56f/FORMATS.md)


## Kartenlexikon in Phase 2

Die deutsche und englische Kartenbeschreibung, der jeweilige Name und das gemeinsame Motiv werden offline aus der lokal geöffneten EU-ISO gelesen. Konamis öffentliche deutsche Kartendatenbank dient als Terminologiereferenz. Der Suchindex entsteht im Arbeitsspeicher. Kartenarchive, Bilder, Volltextindex, lokale Texte, APK-Schlüssel und -Passwörter bleiben außerhalb der verteilten Patches. [Konamis Kartendatenbank](https://www.db.yugioh-card.com/yugiohdb/card_search.action?request_locale=de)
