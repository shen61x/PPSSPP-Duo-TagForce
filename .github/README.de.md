# TagForce-Duo

**Ein Begleiter auf dem zweiten Display für Yu-Gi-Oh! GX Tag Force 3 auf Android-Handhelds**, als inoffizieller Fork von [PPSSPP-Duo](https://github.com/mkaflowski/PPSSPP-Duo), das auf dem PSP-Emulator [PPSSPP](https://github.com/hrydgard/ppsspp) aufbaut.

Oben läuft das PSP-Spiel unverändert. Unten zeigt der Begleiter, was das Spiel weiß, aber nur klein oder gar nicht anzeigt: die ausgewählte Karte mit vollständigem Text und HD-Bild aus deiner eigenen Disc, beide Lebenspunkte, Spielzug und Phase, eine Übersicht der Deck-Rezepte und optionale Spielhilfen.

> **Inoffizielles Projekt.** TagForce-Duo steht in keiner Verbindung zu PPSSPP, PPSSPP-Duo, Konami oder AYN und wird von ihnen weder unterstützt noch empfohlen. Bitte melde Probleme mit TagForce-Duo nicht bei PPSSPP oder PPSSPP-Duo. Yu-Gi-Oh! und Tag Force sind Marken ihrer jeweiligen Inhaber.
>
> **Keine Spieldateien enthalten.** Du brauchst eine eigene Kopie des Spiels (siehe [Unterstütztes Spiel](#unterstütztes-spiel)). Die App liest Kartenbilder und -texte zur Laufzeit aus dieser Kopie und speichert nichts davon zusätzlich.

English version: [README.md](README.md)

## Screenshots

<p align="center">
  <img src="../tagforce/screenshots/duel-hd-card-view.png" width="480" alt="Duell auf dem AYN Thor: oben das Duellfeld in 16:9, unten die ausgewählte Karte mit HD-Bild und vollständigem Text">
</p>
<p align="center"><sub><b>Duellansicht.</b> Oben zeichnet das Spiel das Duellfeld selbst in echtem 16:9. Unten die ausgewählte Karte mit HD-Bild und vollständigem Text aus deiner eigenen Disc, beide Lebenspunkte, Spielzug und Phase. Duellgeschwindigkeit 2× mit 60 FPS.</sub></p>

<table>
  <tr>
    <td width="50%" align="center"><img src="../tagforce/screenshots/deck-recipes-characters.png" width="380" alt="Deck-Rezepte nach Charakteren mit Vorschau von Jaden Yuki und Statuszeile nach einer Deckübernahme"></td>
    <td width="50%" align="center"><img src="../tagforce/screenshots/deck-recipes-deck-list.png" width="380" alt="Die zehn Decks von Jaden Yuki als Kartenraster mit Deckvorschau"></td>
  </tr>
  <tr>
    <td valign="top"><sub><b>Deck-Rezepte nach Charakteren.</b> Die Rezepte des Spiels mit einer Vorschau je Charakter. Die Statuszeile unten bestätigt eine <b>Deckübernahme</b>: „Jaden Yuki 10“ ist das aktuelle Deck, das bisherige Deck liegt gesichert in Rezeptplatz 5.</sub></td>
    <td valign="top"><sub><b>Decks eines Charakters.</b> Kartenraster, Größen von Haupt-, Extra- und Sidedeck, Monster, Zauber und Fallen sowie der eigene Bestand. Oben das Spielfeld des Storymodus (hier mit der Spielhilfe „DP auf Maximum“).</sub></td>
  </tr>
</table>

<sub>Screenshots von TagForce-Duo 0.3.2 auf dem AYN Thor mit deutscher Oberfläche. Die sichtbaren Spielgrafiken gehören ihren Rechteinhabern und dienen nur der Veranschaulichung der Software; sie sind weder Teil der Software dieses Repositorys noch der APK, die keine Spieldateien enthalten.</sub>

## Stand

| Version | Stand |
|---|---|
| **0.6.0** | Aktuelle Version, **noch nicht auf dem Gerät getestet** (vor der Geräteabnahme veröffentlicht): GX-Design für das untere Display (Hauptmenü mit Jaden Yuki aus dem Titelbild deiner eigenen Disc, Einstellungen, Deck-Rezepte). |
| 0.5.0 | Vorige Version, auf dem AYN Thor getestet: integrierter Updater (Update von 0.4.0, GitHub-Abfrage, Downgrade-Schutz, vollständiges Update zwischen zwei Testversionen). |
| 0.4.0 | Vorige Version, auf dem AYN Thor getestet (fünf europäische Sprachen, Automatik, gespeicherte Sprachwahl). |
| 0.3.2 | Version mit Deckübernahme und fehlenden Karten (im Labor geprüft). |
| 0.3.1 | Auf dem AYN Thor getestet; nicht als GitHub-Release veröffentlicht. |

Änderungen je Version: [CHANGELOG](https://github.com/shen61x/PPSSPP-Duo-TagForce/blob/main/tagforce/CHANGELOG.md) · Planung: [ROADMAP](https://github.com/shen61x/PPSSPP-Duo-TagForce/blob/main/tagforce/ROADMAP.md) · ausführliche deutsche Dokumentation: [tagforce/docs](https://github.com/shen61x/PPSSPP-Duo-TagForce/tree/main/tagforce/docs)

## Geräte

- Android-Handhelds mit zwei Displays, die PPSSPP-Duo unterstützt. **Getestet nur auf dem AYN Thor.**
- Android 8.0 (API 26) oder neuer, 64-Bit-ARM (`arm64-v8a`). Andere ABIs werden nicht gebaut.
- Die App installiert sich als `org.tagforceduo.android` mit eigenem Speicher neben PPSSPP und PPSSPP-Duo, die unverändert bleiben. Im Launcher heißt sie „PPSSPP-Duo“ mit dem originalen PPSSPP-Symbol.

## Unterstütztes Spiel

| Spiel | Region | ID | Disc-Version |
|---|---|---|---|
| Yu-Gi-Oh! GX Tag Force 3 | Europa | `ULES01183` | 1.02 |

Bevor der Begleiter etwas liest oder ändert, prüft er Spiel-ID, Disc-Version und einen Fingerabdruck des Hauptprogramms. Andere Regionen oder Versionen werden nicht erkannt und laufen wie in PPSSPP-Duo. Die übrigen PPSSPP-Duo-Mods bleiben im Code, werden in diesem Fork aber nicht getestet.

Du brauchst ein eigenes Abbild (ISO oder CSO) einer Disc, die du besitzt. Dieses Projekt stellt keine Spieldateien bereit, verlinkt keine und hilft nicht bei deren Beschaffung.

## Funktionen

Alle folgenden Funktionen sind umgesetzt und auf dem AYN Thor getestet (mit Version 0.3.1, die Sprachen mit 0.4.0, der Updater mit 0.5.0), sofern nicht anders angegeben. Spielhilfen sind **standardmäßig aus**.

**Unteres Display im Duell**
- Lebenspunkte beider Seiten, Spielzug, Phase und aktive Seite.
- Die ausgewählte sichtbare Karte: Name, Stufe, Eigenschaft, Typ, aktuelle ATK/DEF auf dem Feld, HD-Bild und vollständiger Kartentext aus deiner Disc, in der Sprache des Spiels (siehe [Sprachen](#sprachen)). Tippen vergrößert das Bild.
- Nur öffentliche Informationen: verdeckte Karten des Gegners werden nie gezeigt.

**Oberes Display im Duell**
- *Duo-Spielfeld* (standardmäßig an): Das Spiel zeichnet das Duellfeld selbst in echtem 16:9 (geänderter Zeichencode, ohne Strecken und ohne Balken). Szenen, Menüs und Ergebnis bleiben Vollbild wie im Original. Jederzeit abschaltbar.
- *Duellgeschwindigkeit* 1×, 2× oder 4×: Das Spiel berechnet im Duell mehrere Spielframes pro Bild. Optional 60 FPS bei 2× und 4×. Musik und Ton behalten Tempo und Tonhöhe. Solange eine Taste gehalten wird, läuft das Duell normal.

**Unteres Display außerhalb von Duellen**
- Hauptmenü mit Version, Bereitschaftsanzeige, Karte „Deck-Rezepte“ und Einstellungskacheln.
- *GX-Design (0.6.0, noch nicht auf dem Gerät getestet)*: abgeschrägte Metallrahmen, dunkelblaue Verläufe und goldene Hervorhebungen; im Hauptmenü Jaden Yuki aus dem Titelbild deiner eigenen Disc hinter dem Kartenstapel. Wie die Kartenrückseiten wird das Bild zur Laufzeit von deiner Disc gelesen und ist weder Teil der APK noch dieses Repositorys.
- *Deck-Rezepte*: die 462 Rezepte des Spiels von 125 Charakteren und dem Spieler, nach Charakter oder nach Typ, Eigenschaft, Strategie oder Kartenserie gruppiert, dazu die eigenen Decks des geladenen Spielstands und Favoriten. Suche (eigene Tastatur), Filter, Raster oder Liste, Haupt-/Extra-/Sidedeck, Monster/Zauber/Fallen, vorhandene und fehlende Karten sowie die Booster mit fester Kartenliste, die eine fehlende Karte enthalten.
- Einstellungen mit Reitern für Anzeige, Duell (die Optionen des Spiels wie automatisches Ziehen, Animationen, Nachrichtentempo) und Spielhilfen.

**Spielhilfen** (ändern den geladenen Spielstand im Speicher; dauerhaft erst durch Speichern im Spiel)
- DP-Multiplikator ×1/2/3/5/10 und „DP auf Maximum“.
- Freundschaftsmultiplikator und „Freundschaft aller“ bis zur Grenze des aktuellen Story-Kapitels.
- „Fehlende Karten ×3“: mindestens drei Exemplare jeder sammelbaren Karte.
- „Bannliste aufheben“ (Ausschalten stellt die Liste der Disc wieder her).
- „Alle Booster ins Sortiment“ und „Booster sofort öffnen“.

**Spielstände und Frontends**
- Export und Import von Tag-Force-3-Spielständen als ZIP im Emulator-Hauptmenü.
- Start aus [Cocoon](#start-aus-cocoon) und anderen Frontends; „Beenden“ im Pausenmenü kehrt zum Frontend zurück.

**Updates (neu in 0.5.0, auf dem AYN Thor getestet)**
- Ein integrierter Updater unter Einstellungen → System installiert neuere Releases dieses Repositorys nach ihrer Prüfung; siehe [Updates](#updates).

**Deckfunktionen (seit 0.3.2; im Labor geprüft)**
- *Deck übernehmen*: macht ein Rezept nach einer Bestätigung zum aktuellen Deck (Haupt-, Extra- und Sidedeck). Das bisherige Deck wird vorher in einen freien Rezeptplatz gesichert und lässt sich im Spiel zurückladen. Nur im Hauptmenü des Spiels oder auf dem Spielfeld im Storymodus, nie im Duell, im Deck-Editor, im Laden oder während das Spiel speichert.
- *Fehlende Karten*: benötigte, vorhandene und fehlende Exemplare je Karte, ein Reiter „Fehlt“ und das Ergänzen genau der fehlenden Exemplare einer Karte oder eines ganzen Decks.

**Sprachen (neu in 0.4.0, auf dem AYN Thor getestet)**
- Karten, Deck-Rezepte und alle Texte des unteren Displays auf Englisch, Deutsch, Französisch, Italienisch oder Spanisch, automatisch nach der Sprache des Spiels oder von Hand gewählt (siehe [Sprachen](#sprachen)).

## Sprachen

Die europäische Disc enthält fünf vollständige Kartenarchive. TagForce-Duo liest das der angezeigten Sprache aus deiner Disc; die HD-Bilder sind für alle gleich.

| Sprache | Kartenarchiv | Karten | Kartenbegriffe | Oberfläche |
|---|---|---|---|---|
| English | `cardinfo_eng.ehp` | 3.553 | TCG-Begriffe | ja |
| Deutsch | `cardinfo_ger.ehp` | 3.553 | TCG-Begriffe | ja |
| Français | `cardinfo_fra.ehp` | 3.553 | Begriffe des Spiels | ja (0.4.0) |
| Italiano | `cardinfo_ita.ehp` | 3.553 | Begriffe des Spiels | ja (0.4.0) |
| Español | `cardinfo_spa.ehp` | 3.553 | Begriffe des Spiels | ja (0.4.0) |

- **Auto** (Standard): Das untere Display folgt der Sprache, in der Tag Force 3 läuft. Das Spiel wählt sie selbst: auf seinem Sprachbildschirm beim ersten Start, unter *Spracheinstellungen* im Hauptmenü oder aus dem geladenen Spielstand. Android- und Emulatorsprache spielen keine Rolle.
- **Manuell:** Einstellungen → Anzeige → Sprache: Deutsch, English, Español, Français oder Italiano. Die Wahl bleibt nach einem Neustart erhalten; *Einstellungen zurücksetzen* stellt wieder Auto ein.
- Andere Sprachen ergeben Englisch, ebenso ein beschädigtes oder verändertes Kartenarchiv. Nur das Kartenarchiv der angezeigten Sprache liegt im Speicher.
- Die PSP-Speicherdialoge folgen der Systemsprache des Emulators, die Übertragungsdialoge der Spielstände der Android-Sprache.
- 0.3.x und älter zeigen nur Deutsch oder Englisch nach Emulatorsprache.

## Installation

1. Lade `TagForce-Duo-<Version>-arm64.apk` und `TagForce-Duo-<Version>-arm64.apk.sha256` von der Seite [Releases](https://github.com/shen61x/PPSSPP-Duo-TagForce/releases).
2. Prüfe die Datei: `sha256sum -c TagForce-Duo-<Version>-arm64.apk.sha256` (oder vergleiche mit der SHA-256 in den Release-Hinweisen).
3. Installiere die APK auf dem Gerät (Android fragt nach der Erlaubnis für diese Quelle). Updates installieren sich über die vorige Version, weil jede Version mit demselben Schlüssel signiert ist.
4. Starte TagForce-Duo, öffne dein Tag-Force-3-Abbild über die PPSSPP-Dateiauswahl und starte das Spiel. Der Begleiter erscheint auf dem zweiten Display.
5. Spielstände liegen im eigenen Speicher der App. Einen vorhandenen Spielstand holst du über **Tag-Force-3-Spielstände → Importieren** im Emulator-Hauptmenü herein; exportiere deine Spielstände auf demselben Weg vor einer Deinstallation.

**Obtainium:** `https://github.com/shen61x/PPSSPP-Duo-TagForce` hinzufügen, APK-Filter `TagForce-Duo-.*-arm64\.apk$`, Vorabversionen aus. Releases verwenden die Tags `tagforce-vX.Y.Z`. (Mit Obtainium noch nicht getestet.)

Probiere Spielhilfen und Deckfunktionen zuerst mit einer Kopie deines Spielstands aus und exportiere deine Spielstände vorher.

## Updates

Ab 0.5.0 findet und installiert Einstellungen → System → **Updates** neue Versionen:

- **Suchen** liest das neueste stabile GitHub-Release dieses Repositorys (Tag `tagforce-vX.Y.Z`). **Änderungen** zeigt die Release-Notizen, **Herunterladen** zeigt den Fortschritt in Prozent und lässt sich abbrechen, **Installieren** erscheint erst, wenn der Download jede Prüfung bestanden hat. **Später** blendet eine Version im Hauptmenü aus.
- Prüfungen vor dem Angebot zur Installation: HTTPS nur von GitHub, SHA-256-Prüfsummendatei und GitHubs Digest, Größe, Paketname, **dasselbe Signaturzertifikat wie die installierte App**, höhere Version und versionCode, Versionsnummer des Releases, Android-Version und arm64. Danach fragt Androids eigener Installer; keine stille Installation, kein Root.
- Nicht während eines Duells oder Speichervorgangs. Vorher im Spiel speichern: Der Emulator beendet sich vor Androids Installationsdialog, danach die App neu starten. Spielstände, Einstellungen, Decks und Favoriten bleiben.
- **Automatisch nach Updates suchen** ist standardmäßig aus. Eingeschaltet prüft die App höchstens einmal täglich beim Start, nie im Duell, und zeigt nur einen dezenten Hinweis hinter der Version im Hauptmenü; sie lädt und installiert nie von selbst.
- Kein GitHub-Konto, kein Token, keine anderen Server; gesendet werden nur die Update-Anfragen. Ohne Internet funktioniert alles andere wie bisher.
- Neue Berechtigungen in 0.5.0, nur für den Updater: Internet und „Unbekannte Apps installieren“ (Android fragt einmal). PPSSPPs eigene Versionsprüfung bleibt aus.

## Start aus Cocoon

Cocoon ab 3.12 kennt eigene Player. Lege für PlayStation Portable einen Player mit der App `org.tagforceduo.android/org.ppsspp.ppsspp.PpssppActivity`, Übergabe `uri` und Typ `application/octet-stream` an oder importiere die fertige Plattformdatei [`tagforce/cocoon/psp-tagforce-duo.yaml`](https://github.com/shen61x/PPSSPP-Duo-TagForce/blob/main/tagforce/cocoon/psp-tagforce-duo.yaml). Wähle diesen Player nur für Tag Force 3. Anleitung: [`tagforce/cocoon/ANLEITUNG.md`](https://github.com/shen61x/PPSSPP-Duo-TagForce/blob/main/tagforce/cocoon/ANLEITUNG.md).

## Bauen

Der Fedora-Build verwendet Android-SDK 37, NDK 29.0.14206865, CMake 3.31.6 und Temurin-JDK 17.0.21.1+2. Der manuelle GitHub-Workflow baut unsignierte APKs aus einem gewählten Quellcommit. Der Maintainer prüft das Artefakt und signiert Release-APKs lokal auf Fedora. Beide Buildwege und das Signieren mit einem eigenen Schlüssel sind in [tagforce/BUILDING.md](https://github.com/shen61x/PPSSPP-Duo-TagForce/blob/main/tagforce/BUILDING.md) beschrieben. Automatisierte Tests laufen bei Pushes auf `main`.

## Bekannte Einschränkungen

- Nur Tag Force 3 EU `ULES01183` 1.02, nur auf dem AYN Thor getestet.
- 60 FPS nur bei 2× und 4×; bei 1× müssten alle Bildzähler des Spiels geändert werden.
- Bei eingeschaltetem WLAN (Netzwerkduelle) bleibt die Duellgeschwindigkeit bei 1×.
- Die Tastatur der Decksuche bleibt QWERTZ (die Suche ignoriert Akzente).
- Spielhilfen und Deckfunktionen ändern den Spielstand im Speicher; dauerhaft erst nach dem Speichern im Spiel. Zuerst mit einer Kopie ausprobieren.
- „Alle Partner freischalten“ gibt es nicht (keine unabhängige Bedingung gefunden), und 22 der 48 Booster bleiben „Ausverkauft“, bis das passende Kapitel erreicht ist (das entscheidet der Laden selbst).
- Keine automatische Spielstandsicherung; Export und Import verwenden.
- Actions-Artefakte enthalten unsignierte APKs zur lokalen Prüfung und Signierung.
- Updater (0.5.0): Nach der Installation die App selbst neu starten. Unter Android 8.x kann die App die Signatur eines Updates eventuell nicht lesen und bietet dann keine Installation an; die APK dann von Hand installieren. Versionen vor 0.5.0 haben keinen Updater.

## Lizenz

TagForce-Duo ist freie Software unter der **GNU General Public License, Version 2 oder (nach deiner Wahl) jeder späteren Version**, wie PPSSPP und PPSSPP-Duo. Lizenztext und Hinweise der enthaltenen Komponenten stehen in [LICENSE.TXT](https://github.com/shen61x/PPSSPP-Duo-TagForce/blob/main/LICENSE.TXT); die ursprünglichen Urhebervermerke bleiben in allen Dateien erhalten. Jedes Release nennt den genauen Quell-Commit und Tag. Details: [tagforce/LICENSES.md](https://github.com/shen61x/PPSSPP-Duo-TagForce/blob/main/tagforce/LICENSES.md).

## Danksagungen

- [PPSSPP](https://github.com/hrydgard/ppsspp) von Henrik Rydgård und Mitwirkenden: der Emulator.
- [PPSSPP-Duo](https://github.com/mkaflowski/PPSSPP-Duo) von Mateusz Kafłowski und Mitwirkenden: das Grundgerüst für Mods auf dem zweiten Display.
- [ygotfToolkit-Formatnotizen](https://github.com/eireetm/ygotfToolkit) von eireetm: öffentliche Beschreibungen von Tag-Force-Dateiformaten, die bei der Analyse halfen (kein Code übernommen).
- Entwickelt mit Unterstützung von Claude (Anthropic); die betreffenden Commits weisen das aus.
