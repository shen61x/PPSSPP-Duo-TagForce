# TagForce-Duo aus Cocoon starten

**Status: unbestätigt.** Die Konfiguration folgt der offiziellen PSP-Definition von Cocoon und ist statisch gegen Manifest und Paket-ID geprüft (`tests/test-cocoon.py`). Auf dem AYN Thor ist sie noch nicht getestet.

## Voraussetzungen

- Cocoon 3.12 oder neuer (26. November 2026). Erst diese Version kennt „Custom players“.
- TagForce-Duo (`org.tagforceduo.android`, App-Name „PPSSPP-Duo“) ist installiert und das Spiel lässt sich darin direkt starten.
- Andere PPSSPP-Installationen bleiben unverändert; TagForce-Duo ersetzt keine von ihnen.

## Variante A: Player im Dialog anlegen (empfohlen)

1. In Cocoon **Einstellungen → Library & data → Platforms → Custom players** öffnen und **Y** drücken.
2. Plattform **PlayStation Portable** wählen, als App **PPSSPP-Duo** (Paket `org.tagforceduo.android`).
3. Als Übergabe des Spiels die URI-Variante wählen, die Cocoon auch für PPSSPP verwendet (`game: uri`).
4. Das Spiel *Yu-Gi-Oh! GX Tag Force 3* in Cocoon mit **Y → Edit → Player** auf diesen Player stellen. Andere PSP-Spiele behalten ihren bisherigen Player.

## Variante B: Plattformdatei importieren

1. `psp-tagforce-duo.yaml` aus diesem Ordner auf den Thor kopieren, z. B. nach `Download/`.
2. In **Einstellungen → Library & data → Platforms → Custom players** **Select** drücken und die Datei wählen.
3. Wie oben beim Spiel den Player **TagForce-Duo** wählen.

Die Datei entspricht Cocoons eigener `psp.yaml`. Die vier PPSSPP-Player sind unverändert enthalten, damit ein Import keinen von ihnen entfernt; neu ist nur:

```yaml
  - name: TagForce-Duo
    app: org.tagforceduo.android/org.ppsspp.ppsspp.PpssppActivity
    category: default
    game: uri
    type: application/octet-stream
    files: [cso, chd, elf, iso, pbp, prx]
```

Cocoon lädt seine Plattformdateien alle sechs Stunden neu. Ob ein Import eine spätere Aktualisierung übersteht, ist nicht dokumentiert; Variante A ist deshalb vorzuziehen.

## Verhalten beim Start

- **Start:** Cocoon ruft `PpssppActivity` der TagForce-Duo-APK direkt auf (`ACTION_VIEW` mit der Spiel-URI). PPSSPP startet das Spiel ohne Umweg über das Hauptmenü.
- **Dateizugriff:** TagForce-Duo hat keine allgemeine Speicherberechtigung. Das Spiel muss als `content://`-URI mit Leserecht übergeben werden, so wie es Cocoon für PPSSPP tut. Eine reine Dateipfad-Übergabe (`file:///storage/…`) funktioniert nur für Dateien, die die App ohnehin lesen darf. *Unbestätigt, auf dem Thor prüfen.*
- **Spielstände:** Es gilt derselbe private Memory Stick wie beim Start aus der App selbst. Import und Export im Emulator-Hauptmenü bleiben unverändert.
- **Zweites Display:** Die Duo-Ansicht öffnet sich wie beim normalen Start auf dem unteren Display. Cocoon startet Apps seit 3.12 auf dem Hauptdisplay; für TagForce-Duo dort nichts umstellen. *Unbestätigt: Ob Cocoons eigene Anzeige auf dem zweiten Display die Duo-Ansicht verdeckt, ist auf dem Thor zu prüfen.*
- **Zurück zu Cocoon:** Wird TagForce-Duo mit einem Spiel gestartet (also von Cocoon oder einem anderen Frontend), heißt der Eintrag im PPSSPP-Pausenmenü „Beenden“ statt „Zum Menü“. Er schließt die App, und Android kehrt zu Cocoon zurück. Das ist PPSSPPs eigene Option `--pause-menu-exit`; ab 0.3.1 setzt TagForce-Duo sie bei jedem Spielstart per `ACTION_VIEW`. Beim Start über das App-Symbol bleibt „Zum Menü“. *Unbestätigt.*

## Andere Frontends

Jedes Frontend, das eine Android-Activity mit `ACTION_VIEW` und einer `content://`-Spiel-URI starten kann, kann TagForce-Duo genauso aufrufen: Komponente `org.tagforceduo.android/org.ppsspp.ppsspp.PpssppActivity`, MIME-Typ `application/octet-stream` (die Activity nimmt jeden Typ an). Für ES-DE, Daijishō oder Beacon ist dafür ein eigener Emulator-Eintrag mit genau dieser Komponente nötig. Deren Konfigurationssyntax ist hier nicht geprüft; *unbestätigt*.

## Quellen

- Cocoon 3.12, „Custom players“: https://cocoon-shell.com/news/cocoon-3-12/
- Offizielle PSP-Definition: https://github.com/KansoMirai/CocoonFE/blob/main/android/psp.yaml
- Einrichtung von Emulatoren: https://cocoon-shell.com/wiki/emulator-setup
