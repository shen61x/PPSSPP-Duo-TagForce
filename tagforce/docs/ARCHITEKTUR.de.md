# Architekturkonzept

Stand 30. November 2026. Diese Datei beschreibt die native Integration und ihren Prüfstand. [ANALYSE.md](ANALYSE.md) enthält die Belege für vorhandenen Code und Datenformate.

## Basis und Projektgrenzen

TagForce-Duo basiert auf **PPSSPP-Duo `duo-v0.13.0`**. Die vorhandene Android-Presentation, der Controllerpfad und die native Brücke bilden den Host. Der neue Code besteht aus einem TF3-Adapter, einem Kartenleser und einer Android-Ansicht. Die bestehende TF1-Funktion eignet sich als Vergleich und Regressionstest. Der spätere Upstream-Beitrag ist ein Patch für das vorhandene PPSSPP-Duo. Der zusätzliche APK-Patch verwendet eine eigene Application-ID und private Ablage für die parallele Testinstallation. Der geprüfte Host lädt Mods ausschließlich aus der einkompilierten Registry.

Dieser Aufbau benötigt eine zusätzliche Android-View-Hierarchie und eine Spielfläche. Ein direktes Portieren auf den aktuellen PPSSPP-Master würde die Brücke und den Mod-Host neu integrieren müssen. Eine Begleiter-App im getrennten Prozess würde einen zusätzlichen Zugriffspfad und Synchronisierung erfordern. Duos vorhandener In-Process-Pfad ist die kürzeste Grundlage mit belegter Thor-Unterstützung. PokéDaisy liefert das Vorbild für die UI-Aufteilung und den Datenfluss.

```mermaid
flowchart LR
    ISO[Eigene PSP-ISO im Lesemodus] --> PSP[PPSSPP-Kern]
    PSP --> TOP[Oberes Display mit PSP-Spiel]
    PAD[Thor-Controller] --> PSP
    PSP --> RAM[Native Momentaufnahme am Frame]
    PSP --> DISC[Begrenzte Disc-Leseaufträge]
    RAM --> ADAPTER[Spielprofil und TF3-Adapter]
    DISC --> KATALOG[Deutscher Kartenkatalog und Bilddekodierung]
    ADAPTER --> MODEL[Duell- und Kartenansichtszustand]
    KATALOG --> MODEL
    MODEL --> LOWER[Android Presentation auf dem unteren Display]
    TOUCH[Scrollen und Bildansicht] --> LOWER
    PSP --> SAVES[Eigener Memory Stick]
```

## Vertrag zwischen Emulator, Profil und Ansicht

| Baustein | Aufgabe und Grenze |
|---|---|
| Duo-Host | Erkennt Displays, hält den Fokus oben und verwaltet Präsentation, Status und Mod-Lebenszyklus. Registriert TF3 als eigene eingebaute `DuoMod`-Implementierung. |
| Spielprofil | Deklariert Spiel-ID, akzeptierte Revision und Modul-Fingerabdruck, Szenenerkennung, belegte Speicherfelder mit Typ, Endianness, Resolver und Plausibilitätsregeln, Disc-Katalogformat und unterstützte Ansichten. |
| RAM-Adapter | Liest zusammengehörige Felder aus einer Momentaufnahme. Verwaltet dynamische Anker pro Spielsitzung und erzeugt strukturierte und unveränderliche Duellzustände. |
| Kartenanbieter | Löst eine validierte interne Karten-ID mit Sprachkennung und Bildvariante auf. Verwaltet Text, Basiseigenschaften, Vorschau und HD-Angebot als getrennte Ergebnisse. |
| Darstellung | Rendert den aktuellen Duellzustand und die passende Kartenansicht. Behandelt Laden, Fehlstellen und Touch ohne direkte PSP-RAM- oder Dateizugriffe. |

Jedes neue Spiel bekommt einen Adapter mit eigenem Zustand. Verwandte Tag-Force-Ausgaben können bestätigte EHP-, CIP- und Kartenmodellteile teilen. Andere PSP-Spiele können den Duo-Host und die Momentaufnahme verwenden und eigene Domänenmodelle definieren. Die erste Implementierung bleibt bei einkompilierten Modulen, wie der vorhandene Duo-Host.

## Spielerkennung und Datengültigkeit

1. Die native Brücke liefert `DISC_ID` und `DISC_VERSION` aus `PARAM.SFO`. Die lokale ISO bestätigt `ULES01183` und `1.02`. Der Mod prüft die Kombination und einen versionierten Inhaltsfingerabdruck aus den für das Profil relevanten Disc-Modulen. Voll-ISO-SHA-256 dient separat als lokaler Referenz- und Integritätsnachweis bei der Entwicklung.
2. Ein bekanntes Spiel mit ungeprüftem Build erhält eine lokalisierte Statusanzeige. Der Adapter aktiviert keine RAM-Watches für diesen Build. Bei anderen Spielen greifen die normalen Duo-Mods. Der Begleiter folgt der Emulatorsprache. Bei Deutsch wird `cardinfo_ger.ehp` verwendet. Bei den übrigen Sprachen wird `cardinfo_eng.ehp` verwendet.
3. Während eines laufenden Spiels wird geprüft, ob das benötigte Duel-Overlay und eine belegte Duellszene aktiv sind. Ein fester Offset gilt nur für den nachgewiesenen Build und nach Modulprüfung. TF3 löst die verschiebbare Basis des geladenen PSP-Moduls auf und addiert die bestätigten Offsets. Das Profil benötigt keine Heap-Pointer-Kette.
4. Bei unbekannten oder mehrdeutigen Treffern bleibt das Ergebnis leer. Ein Pointer muss mit passender Ausrichtung und Feldgröße in einen validen PSP-RAM-Bereich zeigen. Geprüft werden auch Addition ohne Überlauf, Nullwert, erforderliche Bytes, Strukturmerkmale und die Beziehungen zwischen mehreren Feldern. Eingelesene ID, Phase und Seitennummer bleiben optional, bis ihre Domäne bestätigt ist.

Die RAM-Epoche invalidiert die Watch-Daten bei Start, Stopp, Reset, UMD-Wechsel und vor dem Laden eines Emulatorzustands. Der Disc-Cache verwendet einen separaten Schlüssel aus Pfad, Revision und Mount-Generation. Ein expliziter Neustart desselben Abbilds behält die Generation. Ein neuer Spielstart, auch an derselben URI, und ein erfolgreicher UMD-Wechsel erhalten eine neue Generation. Beim Neustart vergleicht die Brücke zusätzlich die verfügbare Dateigröße und Zeitstempel. Ein Provider, der einen externen Austausch an derselben URI mit identischen Metadaten meldet, ist nur durch einen neuen Spielstart zuverlässig unterscheidbar.

Der verifizierte Katalog, Index und JPEG-Kopf sowie die LRU-Caches bleiben im Prozess über Save-State, Resume und den Neuaufbau der Presentation erhalten. RAM-Watches, Auswahl und offene Aufträge gehören der aktuellen RAM-Epoche. Ein Ergebnis wird vor der Übergabe an die Ansicht an beiden Generationen und am aktuellen Infofeld geprüft. Der Host leert die LRU-Caches bei gemeldetem Speicherdruck.

## Frame-Aufnahme, Modell und Hintergrundarbeit

Als Einstieg werden Duos Watches für die Erkundung genutzt. Für die verlässliche Anzeige wird ein gemeinsamer Abruf der für TF3 benötigten Watch-Daten und ihres Gültigkeitszustands vorgesehen. Die Brücke übernimmt am Frame nach der Bereichsprüfung eine Momentaufnahme mit laufender Frame-ID und Sitzungskennung. Ein JNI-Abruf liefert das Paket für den Adapter, damit Karte und LP dieselbe Probe verwenden. Die Lösung bleibt für andere Duo-Mods kompatibel. Nur bei aktivem Begleiter werden die nötigen Bereiche gelesen. Adressauflösung und Wiederholungen laufen begrenzt, etwa bei Modulwechsel, mit Pausen zwischen Versuchen und auf einzelne Ankerbereiche begrenzt.

`TagForce3Profile.Duel` enthält beide LP-Werte, Phase, Zugseite, Spielzugnummer und sichtbare Karten-ID. Zur Gültigkeit prüft die Java-Seite Disc-Pfad, Revision und Watch-Epoche. Für „keine Auswahl“, „verdeckt“, „lädt“, „Pause“, „unbekannt“ und „außerhalb eines Duells“ gibt es eigene Darstellungszustände. Die Ansicht verfolgt nur Informationen, die der Spieler im Spiel sehen darf. Die Identität verdeckter gegnerischer Karten bleibt verborgen. Unbekannte Werte werden als fehlend behandelt. Beim App-Pausemenü kann ein valider Stand sichtbar bleiben und als pausiert markiert werden.

Der Android-Mod pollt bei aktiver Anzeige alle 100 ms. Er stößt einen fehlenden HD-Slot direkt nach der Textdekodierung an. Ein Worker dekodiert Text und Bild, und der Hauptthread zeigt Ergebnisse der aktuellen Auswahl. Der Emulationsthread bearbeitet höchstens einen Leseauftrag pro Frame. Der Metadatenblock ist auf 256 KiB begrenzt und ein HD-Slot umfasst 160 KiB. Die Gerätemessung soll zeigen, ob kleinere Blöcke sinnvoll sind.

Ein nicht angenommener oder zu kurzer Disc-Read wird zweimal mit 250 bzw. 500 ms Abstand wiederholt. Bei wiederholtem I/O-Ausfall zeigt die Ansicht einen eigenen Wiederholungsstatus. Weiter geht es auf Antippen, bei Resume oder in einer neuen RAM-Epoche. Nur ein vollständig gelesener, ungültiger Inhalt sperrt diese Disc-Version. Nach Arbeitsplatz- oder Dekodierfehlern gibt der Worker den offenen Auftrag im Abschluss frei. Er fängt den begrenzten Arbeitsspeicherfehler bei der Verarbeitung sowie normale Laufzeitfehler ab. Andere schwerwiegende JVM-Fehler propagieren.

## Deutsch, Englisch und Bildpipeline

- Der Katalog öffnet das gewählte Kartenarchiv aus `cardinfo_ger.ehp` und `cardinfo_eng.ehp` in der verifizierten ISO über den Lesepfad. EHP-Mitglieder, Größen, Sprachauswahl, Zeichencodierung, Index und Property-Layout kommen aus dem bestätigten TF3-Profil. Für die tatsächlich vorhandene Beschreibungskodierung werden Wörterbuch- und Kartenverweise mit begrenzter Länge und Rekursion aufgelöst. Leser prüfen Grenzen und unterscheiden interne ID, Datensatzindex und spätere optionale externe Kennungen.
- Erster Bildanbieter ist das eigene CPJ-Archiv der Disc. Index und benötigter Programmabschnitt für den JPEG-Header werden bei Profilstart geprüft. Pro Karte wird der relevante Slot gelesen und außerhalb des Emulationsthreads dekodiert. Bildmaße werden aus den Daten gelesen und begrenzt. Ein passender HD-Eintrag verwendet die native Disc-Auflösung. Ein Platzhalter überbrückt fehlende oder beschädigte Bilddaten. Darstellung und Tests kennzeichnen die tatsächliche Auflösung.
- Ein LRU-Cache enthält bis zu 160 Kartentexte (bis 0.2.7: 48), indiziert nach Sprache und Karten-ID. Eine gemeinsame Bitmap-LRU enthält bis zu 12 MiB der Standardmotive. Der Datenbestand bleibt an die Mount-Generation gebunden. Die beiden Archive können nach Sprachwechsel im Prozess erhalten bleiben. Speicherdruck verwirft Text- und Bild-Caches. (Bis 0.2.6 gab es zusätzlich einen Volltextindex für das Kartenlexikon; er entfällt mit dem Lexikon ab 0.2.7.)
- Basis-ATK/DEF, Typ, Attribut und Level stammen nach Validierung aus der statischen Kartentabelle. Zauber und Fallen erhalten ihren Kartentyp. Monsterfelder sind dort nicht belegt. Spezialwerte wie `?` werden vom Profil abgebildet.

## Anzeige und Eingabe

**Oben** bleibt die PPSSPP-Spielfläche für Spiel, Spielmenüs und reguläre Eingabe. Die Thor-Tasten steuern den PSP-Cursor. Die eingestellte PSP-Spielauflösung und das ursprüngliche Seitenverhältnis werden von der Begleitersicht unabhängig behandelt.

**Unten** steht eine LP-Leiste mit getrennten numerischen Werten. Ein scrollbares Kartenblatt nutzt die volle Breite für Name, Typ, Attribut, Stufe, ATK, DEF, 512×512-Motiv und vollständigen Text. Die Fußzeile hält Zugnummer, Phase und aktive Seite sichtbar. Für die Schriftgröße gibt es eine App-Voreinstellung in `SharedPreferences`. Die Phase-7-Logik ist an eine RAM-Epoche gebunden. Sie übernimmt die vorherige Phase und bestätigt die weiterhin sichtbare ID gegen die aktuelle Momentaufnahme. Ein Duellintro ohne vorherigen Duellstand zeigt die Warteansicht.

Touch im Kartenmodul zoomt das Kartenbild und bedient die Einstellungen. Der Controllerfokus bleibt oben. Ab 0.2.7 öffnet das Modul keinen Texteingabedialog mehr (die Freundschafts-Nummer wird mit −/+ gewählt), damit nichts das obere Spielfeld überdeckt. Die Android-Ressourcen für Deutsch und Englisch verwenden dieselben Schlüssel. Das Kartenmodell nutzt die Typ- und Attributtabellen aus `TagForce3Terms`. Ein Sprachwechsel baut die Ansicht mit dem passenden Ressourcen-Kontext auf.

**Deck-Datenbank (ab 0.3.0):** `TagForce3Decks` (Android-frei, Host-getestet) liest Rezepte, Besitzer, Namen, Lieblingskarten und Booster aus dem für den Fingerabdruck ohnehin vollständig gelesenen `BOOT.BIN` und die eigenen Decks aus einem 19-KB-Ausschnitt des Spielstands. `TagForce3DeckView` zeigt sie nach `Design_0.3.0.png` als Seite des unteren Displays; außerhalb von Duellen ersetzt eine Startseite mit Einstellungskacheln und Datenbank-Karte die leere Kartenansicht. Bilder, Porträts, Kartentexte und der Index werden über eine Warteschlange (neueste Anforderung zuerst, höchstens 48) über denselben Ein-Auftrag-Lesepfad wie die Duellkarte geladen. Vorschaubilder liegen verkleinert in einem eigenen LRU-Cache (6 MiB). Beim Duellbeginn schließt die Datenbank und öffnet sich nach dem Duell wieder; Spielstandwechsel, Reset und Zustandsladen verwerfen eigene Decks und Kartenbestand.

Die Spielstand-Rubrik verweist auf den bestehenden Hauptmenü-Transfer. Weitere QoL-Rubriken sind als gesperrte Statusseiten sichtbar. Es gibt keinen Pfad für PSP-RAM-Schreibzugriffe. Voraussetzungen für eine spätere Freigabe stehen in [ROADMAP.md](ROADMAP.md#phase-2--abnahme-von-020).

## Schutz von ISO und Spielständen

Die Spieleauswahl liest die ISO über SAF. Der private Memory Stick bleibt im App-Datenverzeichnis und die Android-Gerätesicherung bleibt ausgeschaltet. Die Test-App stellt im Emulator-Hauptmenü **Tag-Force-3-Spielstände** bereit. Durch diesen Einstieg läuft bei der Auswahl normalerweise kein PSP-Spiel. Ein Sicherungs-ZIP enthält genau einen TF3-Spielstandordner mit seinem ursprünglichen Namen, auf erster ZIP-Ebene. Das entspricht dem Savedata-Format, das PPSSPP anhand von `PARAM.SFO` und `ICON0.PNG` erkennt. Beim Import wird zusätzlich die Struktur `PSP/SAVEDATA/<Spielstandordner>/…` akzeptiert.

Androids `ACTION_CREATE_DOCUMENT` wählt eine neue Zieldatei. Der Export erstellt vorher ein vollständiges ZIP im App-Cache. `ACTION_OPEN_DOCUMENT` gewährt den lesenden Importzugriff. Der Import kontrolliert Eintragszahl, entpackte Größe, Pfade, CRC und den Slotnamen in der SFO. Er entpackt zunächst im privaten Staging, dann verschiebt er den vollständigen Ordner ohne Ersetzen in `PSP/SAVEDATA`. Ein bestehender Zielordner stoppt den Import. Auch der geerbte ZIP-Dialog des Testpakets verweigert erkannte Überschneidungen mit vorhandenen Save-Dateien. Die Abnahme umfasst Import in eine frische App und in Original-PPSSPP, jeweils mit eigenen Testkopien. [Android Storage Access Framework](https://developer.android.com/training/data-storage/shared/documents-files)

## Implementierungsstand und gemessene RAM-Felder

Im Entwicklungsbaum liegen Android-Ansicht, Lebenszyklus, Formatdecoder und Profil in `android/src/org/ppsspp/ppsspp/duo/games/tagforce/`. `TagForce3Mod` registriert sich beim Duo-Host für `ULES01183`. Es verlangt Revision `1.02`, SHA-256 der vollständigen `rel_duel_draw.prx` und `rel_duel_eng.prx`, SHA-256 der ersten 4 KiB von `rel_duel_mgr.prx` und den Hash des gewählten Spracharchivs. Diese Prüfungen erlauben nur den dafür erstellten RAM-Decoder. Die Prüfungen der drei Module und der Kartentabelle sind in `TagForce3Profile` festgelegt. Ein unbekanntes Disc-Layout zeigt einen Status unten.

Der ARM64-Libretro-Lauf auf PPSSPP `b00192d5` ergab für `modduel_draw` die Modulbasis `0x0983FB00`. Das Profil verwendet Moduloffsets. Auf Android löst PPSSPP den Namen zu einem eindeutigen aktuell geladenen PSP-Modul auf und validiert Offsets und Größe gegen dessen zugewiesenen RAM-Bereich. Es übernimmt drei Fenster mit insgesamt 104 Byte in einem Frame unter demselben Lock. Die Java-Seite lehnt Aufnahmen einer anderen Emulator-Epoche ab. Reset, Save-State-Laden und Rewind lösen eine neue Epoche aus. Der Begleiter überprüft zusätzlich Pfad und Revision, verwirft überholte Ausgaben und hält Bildarbeit je aktiver Auswahl begrenzt.

| Beobachtung | Typ | Relativ zu `modduel_draw` | Adresse im Testlauf |
|---|---|---|---|
| Karten-ID des PSP-Infofelds | `u32` LE | `0x0959A0` | `0x098D54A0` |
| Eigene LP im Duell-HUD | `u32` LE | `0x0A6E40` | `0x098E6940` |
| Gegnerische LP im Duell-HUD | `u32` LE | `0x0A6E44` | `0x098E6944` |
| Zugseite | `u32` LE | `0x0A6E60` | `0x098E6960` |
| Phase | `u32` LE | `0x0A6E6C` | `0x098E696C` |

- Kartenwechsel in der eigenen Hand ergaben `6458 → 6192 → 6457`. Eine offen sichtbare Gegnerkarte ergab `6741`. Bei zwei verdeckten gegnerischen Karten lieferte das vom Mod beobachtete Infofeld `0xFFFFFFFF`. Es werden nur gültige IDs aus dem überprüften aktiven Katalog gerendert. Beim Wechsel zu einem leeren Feld kann das PSP-Infofeld die zuletzt sichtbare Karte beibehalten. Der Begleiter folgt dem Infofeld.
- Auf dem Bildschirm sank die eigene Seite bei einem Angriff von 8.000 auf 6.800 LP, die gegnerische Seite blieb auf 8.000 LP. Beide Beobachtungen stimmen in den passenden RAM-Aufnahmen mit dem HUD überein. Zugseite `0` und `1` wurden beim Wechsel zum Gegner und zurück beobachtet.
- Beobachtete Phasenwerte sind `0` beim Ziehen, `1` in der Standby-Phase, `2` in Main Phase 1, `3` in Battle Phase, `4` in Main Phase 2 und `5` im Übergang zur End Phase. Im Duell-Intro und bei einer Tag-Duell-Zwischensequenz stand `7` im Phasenfeld. Der Mod unterscheidet das Intro von Sequenzen mitten im Duell anhand eines zuvor sichtbaren Duellstands. Während der Sequenz wird eine neue Karte erst im regulären Duellzustand angezeigt.
- Ein im ARM64-Testlauf gespeicherter Zustand der Ziehphase wurde nach einem Reset wiederhergestellt. Vor dem Laden fehlte das Duellmodul. Danach wurden es und dieselben Werte erneut gefunden, einschließlich 8.000 LP je Seite, Zugseite `0` und Phase `0`. Der Test verwendet den Libretro-Kern und seine getrennte Testablage. Auf dem Thor ist die Wirkung des Android-Epochenwechsels separat zu prüfen.
- Die Zugnummer ist eins plus das nullbasierte `u32`-Feld `modduel_eng + 0x24BDE0`. Bei der beobachteten Basis `0x09BE1400` lag es auf `0x09E2D1E0`. Sechs unabhängige Aufnahmen decken Zug 1 nach Revanche, Zug 3 und 8 im Einzelduell sowie Zug 2 und 3 im Tag-Duell ab. Der letzte Tag-Duell-Zähler blieb auch während der Zwischensequenz bei 3.
- Im Tag-Duell stimmen die Seitenwerte beim Wechsel vom eigenen zum gegnerischen Spieler und zum eigenen Partner mit dem HUD überein. Die eigene Seite fiel von 8.000 auf 6.200 LP. Die auf dem PSP-Bildschirm sichtbare Karte Steamroid erschien im RAM als ID 6386. Die Ansicht beschriftet die Zugseite so, dass sie auch für den Partnerzug gilt.
- Nach einer Niederlage mit 0:8.000 LP enthielt selbst der Ergebnisbildschirm noch Kampfphase `3` und Karten-ID 5900. Der Mod zeigt bei einseitig 0 LP den Endstand und „Duell beendet“ und entfernt die letzte Karte. Die beobachteten Felder behalten den Endstand bis in die Startwahl der Revanche. Die neuen 8.000:8.000 LP wurden im folgenden Intro initialisiert. Bis zu diesem Übergang kann der Endstand der vorigen Runde sichtbar bleiben.

Der Begleiter zeigt ATK und DEF als gedruckte Kartenwerte. Er verarbeitet Karteninhalte nur aus der geöffneten ISO und braucht weder ein separates Kartenpaket noch einen Netzdienst. Die Spielgrafik, Musik, Soundeffekte und Eingabebelegung laufen auf den geerbten PPSSPP-Pfaden. Auf Android ist die App-Identität getrennt. Der Memory Stick bleibt app-privat, die Spieleauswahl nutzt lesende SAF-Freigaben, und die App bietet kein Löschen des ausgewählten Spiels an. Der Spielstand-Transfer kann In-Game-Saves im PPSSPP-ZIP-Format sichern oder als neuen Slot importieren. Der Nutzer hat 0.1.1 auf dem Thor gestartet. Die Phase-2-Änderungen werden auf dem Thor mit der signierten APK separat abgenommen.

## GX-Design (0.6.0)

Rein optische Überarbeitung des unteren Displays außerhalb von Duellen (Hauptmenü, Einstellungen, Deck-Rezepte), zentral in `TagForce3Gx`: Palette, abgeschrägte Rahmen (`chamfer`, `Frame`), Metallkanten, Zustandsdrawables, Scrollleisten. `TagForce3Gx.ENABLED = false` stellt das Aussehen von 0.5.0 her. Menüs, Texte, Bedienung, Spielfunktionen, Updater und oberes Display sind unverändert.

**Porträt.** `TagForce3Mod.loadPortrait` liest nach dem Kartenrücken einmal je Disc 66.852 Byte ab Offset 1.145.328 aus `title_menu/title_menu_e.ehp` (`main_title00018.gim`, in allen fünf Spracharchiven gleich) und dekodiert sie mit `GimImage` zu 256 × 256. Gelesen wird nur lesend, nur im GX-Design, nur bei sichtbarem Hauptmenü (`TagForce3View.wantsPortrait()`), nicht im Duell und nicht während anderer Leseaufträge; ein Fehler lässt nur das Bild weg. `TagForce3Gx.portrait()` erzeugt eine unten und seitlich ausgeblendete Kopie (256 KB), `TagForce3Hub.CardPanel` zeichnet sie bilinear hinter den Kartenstapel, beschnitten vom inneren Rahmen. Textspalte ab 52 % der Breite, Kartenstapel bei 38,5 %.

## APK-Updater (0.5.0)

Integrierter Updater unter **Einstellungen → System**, im vorhandenen Design: Zeile „Updates“ (Symbol Pfeil in Ablage, Strichstil der übrigen Symbole) mit installierter und verfügbarer Version, Zustand, den jeweils passenden Schaltflächen (höchstens drei gleichzeitig) und auf Wunsch dem Änderungsprotokoll; darunter der Schalter „Automatisch nach Updates suchen“ (Standard aus). Im Hauptmenü erscheint ein gefundenes Update dezent in Gold hinter dem Versionstitel („TagForce-Duo 0.5.0 · Update 0.5.1“); Antippen öffnet System. Farben, Schriften, Abstände, Menüs und das obere Display bleiben unverändert.

**Aufbau**

| Teil | Aufgabe | Android-frei, Host-Tests |
|---|---|---|
| `TagForce3Update` | Regeln: Versionen, Release-Auswahl, JSON-Leser, Prüfsummendatei, erlaubte Adressen und Weiterleitungen, APK-Prüfung, automatische Prüfung, Hinweis, Installationssperre, Bereinigung, Einstellungen (`Settings` über `Store`) | ja |
| `TagForce3Download` | HTTPS-Transport (`HttpsURLConnection`, Systemvertrauen und Hostnamenprüfung), Weiterleitungen von Hand, Zeitlimits 15 s/20 s, GitHub-Limits, Größenlimits, Streaming in eine Datei mit SHA-256, ABI-Liste aus der APK | ja (auch live gegen GitHub) |
| `TagForce3Updater` | Zustände, ein Hintergrund-Thread (niedrige Priorität, kein Dienst), `PackageManager`-Prüfung, `PackageInstaller`-Sitzung, Einstellungen in `duo_tagforce3`, Bereinigung beim Start | nein (Typprüfung gegen android.jar) |
| `TagForce3UpdateReceiver` | Antwort des Paketinstallers (nicht exportiert, nur über das PendingIntent erreichbar) | nein |
| `TagForce3UpdateTestFeed` | **nur Test-Builds** (`duo/updatetest/src`): beantwortet dieselben GitHub-Adressen aus lokalen Dateien | nein |

Emulator: Statusfeld `utilityDialog` (= `__UtilityDialogActive()`: PSP-Dialog oder Savedata-Thread aktiv) und `DuoModContext.exitApp()` (PPSSPPs eigenes „finish“: `shuttingDown`, `finish()`, `NativeApp.shutdown()`).

**GitHub-Anbindung.** Nur `https://api.github.com/repos/shen61x/PPSSPP-Duo-TagForce/releases/latest` (liefert nur stabile, veröffentlichte Releases), ohne Anmeldung und Token; Kopfzeilen `User-Agent: TagForce-Duo-Updater/<Version>`, `Accept`, `X-GitHub-Api-Version`. Angenommen wird nur `draft=false`, `prerelease=false`, Tag `tagforce-vX.Y.Z` (Zahlen, sonst nichts), Dateien `TagForce-Duo-X.Y.Z-arm64.apk` und `….apk.sha256` mit Status `uploaded` unter genau `https://github.com/shen61x/PPSSPP-Duo-TagForce/releases/download/tagforce-vX.Y.Z/`. Weiterleitungen (github.com → `release-assets.githubusercontent.com`, früher `objects.githubusercontent.com`) werden einzeln geprüft: nur HTTPS, nur die GitHub-Hosts, Port 443, keine Nutzerangaben, höchstens 5. GitHub-Limit (60 Abfragen/Stunde ohne Anmeldung): 403/429 mit `X-RateLimit-Remaining: 0` oder `Retry-After` ergibt „erneut ab HH:MM“. Antworten sind begrenzt (JSON 1 MB, Prüfsummendatei 4 KB, APK 200 MB). Übertragen werden nur diese Anfragen, keine Kennungen, Spielstände oder Einstellungen.

**Versionsvergleich.** `X.Y.Z` numerisch Stelle für Stelle (0.10.0 > 0.9.9). Angeboten wird nur ein Release, das neuer ist als die installierte Version (aus deren `versionName` „X.Y.Z (…)“); gleich oder älter gilt als aktuell (kein Downgrade). Zusätzlich muss der `versionCode` der APK größer sein als der installierte.

**Ablauf.**
1. *Suchen* (von Hand jederzeit außerhalb von Duellen; automatisch nur wenn eingeschaltet): Release lesen, vergleichen, Zustand „aktuell“ oder „verfügbar“.
2. *Herunterladen* (nur auf Antippen): freier Platz ≥ 2 × APK + 32 MB, Prüfsummendatei lesen (eine Zeile `sha256  Name`), mit GitHubs Asset-Digest abgleichen, APK nach `files/tagforce-update/<Name>.part` streamen (64-KB-Puffer, nie ganz im Speicher), Fortschritt in Prozent (höchstens 4 Meldungen/s), Länge und SHA-256 prüfen, umbenennen.
3. *Prüfen*: `getPackageArchiveInfo` mit Signaturzertifikaten: Paketname = installierte App (`org.tagforceduo.android`), **alle Signaturzertifikate gleich** (SHA-256 der Zertifikate; die Prüfsumme allein beweist keine Herkunft), `versionCode` größer, `versionName` = Release-Version, `minSdk` ≤ Android-Version, Bibliotheken für `arm64-v8a` und Gerät arm64. Erst dann „Installieren“; bei jedem Fehler wird die Datei gelöscht und keine Installation angeboten.
4. *Installieren*: nicht im Duell, nicht während eines PSP-Dialogs/Speicherns; zweites Antippen innerhalb von 4 s nach dem Hinweis „Im Spiel gespeichert? … TagForce-Duo wird beendet“. Fehlt Androids Erlaubnis „Unbekannte Apps installieren“, erklärt die Zeile das und „Erlauben“ öffnet die Systemseite. Dann alle Prüfungen erneut, `PackageInstaller`-Sitzung (`setAppPackageName`, `USER_ACTION_REQUIRED` ab Android 12), die Bytes werden beim Schreiben noch einmal gehasht; Android zeigt seinen Bestätigungsdialog, 0,4 s danach beendet sich der Emulator geordnet. Nach Androids Installation startet der Spieler die App neu. Abbruch im Dialog: Update bleibt geprüft und bereit.

**Berechtigungen.** Nur `INTERNET` (Updater; PPSSPPs eigene Versionsprüfung bleibt im TagForce-Build aus, `Config::CheckForUpdate`) und `REQUEST_INSTALL_PACKAGES` (Übergabe an den Paketinstaller). Weiterhin entfernt: Netzwerkstatus, lokales Netz, Speicher, Kamera, Mikrofon, Standort, IR. Kein Root, keine stille Installation, kein Hintergrunddienst, keine dauerhafte Verbindung. `tools/build-fedora.sh` prüft das an jeder APK.

**Automatische Prüfung.** Standard aus, Einstellung `updateAuto` bleibt nach Neustart. Wenn an: beim Start, außerhalb von Duellen und Pausen, höchstens einmal je 24 Stunden (`updateLastCheck`, zählt auch fehlgeschlagene Versuche; Uhr zurückgestellt → erneut), einmal je Prozess. Kein Download, keine Installation, keine Meldung während des Spielens; ohne Netz still. Ein Fund (`updateFound`) zeigt sich im Hauptmenü, bis er installiert ist oder mit „Später“ (`updateDismissed`) zurückgestellt wurde; eine neuere Version meldet sich wieder. „Einstellungen zurücksetzen“ schaltet die automatische Prüfung aus.

**Fehlerbehandlung.** Eigene, übersetzte Meldung je Fall: keine Verbindung, Zeitüberschreitung, TLS-Prüfung, GitHub-Limit (mit Uhrzeit), HTTP-Fehler, unlesbares Release, fehlende Dateien, unsichere Adresse, Prüfsumme, unvollständig, Speicherplatz, Paket, Signatur, Version, kein neuerer versionCode, Android-Version, ABI, beschädigte APK, Duell, Speichern, Erlaubnis, Installation abgebrochen/fehlgeschlagen. Ohne Internet bleibt alles andere unverändert nutzbar.

**Speicherbereinigung.** Abbruch oder Fehler löschen die Teildatei sofort. Beim nächsten Start: Teildateien weg, eine APK, die nicht neuer ist als die installierte App (also nach erfolgreicher Installation), samt Eintrag `update.properties` weg, fremde Dateien weg, alte Installer-Sitzungen verworfen; ein geprüftes, noch nicht installiertes Update wird vollständig neu geprüft und wieder angeboten.

**Testmechanismus (nur Test-Builds).** `tools/build-fedora.sh --updater-test VERSION CODE …` baut mit Gradle-Eigenschaft `tagforceUpdaterTest` ein eigenes Paket `org.tagforceduo.android.updatetest` („PPSSPP-Duo Updatertest“, eigener App-Speicher, gleicher Schlüssel) mit `TagForce3UpdateTestFeed`. Diese Klasse beantwortet die API- und Download-Adressen aus `Android/data/org.tagforceduo.android.updatetest/files/updatetest/` (von `tools/tf3_updatetest.py` erzeugt: `release.json` im GitHub-Format, APK, `.sha256`, optional `settings.properties` mit Rate, simuliertem Abbruch oder HTTP-Status); fehlt `release.json`, fragt sie GitHub wie ein Release. Alle Prüfungen laufen unverändert. Release-APKs enthalten die Klasse nicht; `build-fedora.sh` lehnt eine Release-APK mit ihrer Markierung `TagForce-Duo-Updatertest-Feed` ab und verlangt sie in Test-APKs. Die installierte Release-App und ihre Spielstände bleiben beim Test unberührt; Rückkehr = Test-App deinstallieren.

**Rückfall.** `rollback/0.4.0/` (Patches `e2122d54…`, Quellbaum `38f7db73…`) und die veröffentlichte, auf dem Thor abgenommene APK 0.4.0 in `apk/`. 0.5.0 lässt sich nur über eine neuere Version ersetzen; zurück zu 0.4.0 geht nur über Deinstallation (vorher Spielstände über „Tag-Force-3-Spielstände → Export“ sichern, danach importieren).
