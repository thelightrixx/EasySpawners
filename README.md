# EasySpawners v0.5.2

EasySpawners macht normale Minecraft-Spawner zu einer Einnahmequelle ohne physische Mobs. Spieler bauen Naturspawner mit Behutsamkeit ab, platzieren sie an ihrem Standort und fassen gleiche Typen zu einem Stack zusammen. Der erzeugte Loot bleibt zunächst virtuell und lässt sich im Menü verkaufen oder als Item entnehmen.

## Einrichten

Du brauchst **EconomySystem mit öffentlicher EconomyApi** und eine **MySQL-Datenbank**. Andere Economy-Plugins und Vault ersetzen diese Anbindung nicht.

| Server | Java | JAR-Endung |
|---|---|---|
| Paper/Purpur 1.21.8 | 21 | `paper-1.21.jar` |
| Paper/Purpur 26.1 | 25 | `paper.jar` |

Installiere genau eine Variante. Auch EconomySystem muss zu deiner Serverversion passen. Folia wird nicht unterstützt. Trage nach dem ersten Start die Datenbankverbindung in `plugins/EasySpawners/config/general.yml` ein und starte neu. Jeder Server braucht eine eigene Instanzkennung. `/easyspawners diagnostics` hilft bei der Prüfung.

## Benutzen

<!-- COMMAND-QUICKSTART -->
Mit `/easyspawners` oder `/easyspawners help [Seite]` siehst du die für deine Rechte verfügbaren Befehle. Die Verwaltung folgt `/easyspawners version`, `reload`, `diagnostics` und `update`. Ein Aufruf ohne Unterbefehl zeigt die Hilfe.
<!-- /COMMAND-QUICKSTART -->

Alle Unterbefehle funktionieren auch mit `/es`, `/spawners` und `/spawner`, zum Beispiel `/es menu`, `/spawners list` oder `/spawner production pause`. Diese Kurzformen sind fest im Plugin hinterlegt und stehen auch mit älteren Konfigurationsdateien bereit.

Rechtsklick öffnet das Spawner-Menü. Gleiche Spawner-Items vergrößern den Stack; produziert wird nur bei geladenem Chunk und einem Spieler in Reichweite. Es gibt keine Offline-Nachberechnung.

Als Besitzer entnimmst du mit einem Linksklick auf eine Lootart bis zu einen Stack. Ein Rechtsklick nimmt so viel dieser Art, wie ins Inventar passt. Für alle Lootarten zusammen gibt es weiter den Inventarknopf. „Alles verkaufen“ zeigt vor dem Klick deine Auszahlung an. Als Mitverwalter siehst du deine Provision und den Anteil des Besitzers.

Mit `/easyspawners trust <Spieler>` gibst du den angesehenen Spawner frei. Mitverwalter können unter anderem verkaufen und leere Spawner abbauen. Verkaufserlöse werden zwischen ihnen und dem Besitzer aufgeteilt. [Freigaben und Auszahlungen](docs/index.html#/permissions) beschreiben die Einzelheiten.

Mit `/easyspawners list [Seite]` findest du deine gespeicherten Spawner auch in ungeladenen Chunks. Koordinaten und Ladezustand helfen beim Wiederfinden; die Liste lädt keine Chunks und holt keine Produktion nach.

Mit `/easyspawners menu [Suche ...]` öffnest du die Übersicht für eigene und freigegebene Spawner. Suche nach Namen oder Typen, wechsle die Ansicht und klicke einen Eintrag für den Standort. In der Nähe öffnet der Klick auch das Spawner-Menü. Über das Buch kehrst du zur gleichen Ansicht, Suche und Seite zurück. Die Übersicht lädt keine Chunks.

Als Besitzer kannst du den angesehenen Spawner mit `/easyspawners name Farm Nord` benennen und seine Produktion mit `/easyspawners production pause` oder `resume` steuern. Namen und Pausen bleiben nach Neustarts erhalten. Das Menü zeigt Füllstand, erwarteten Stundenwert und den Grund für einen Stillstand. [Menüs und Übersicht](docs/index.html#/gui) erklären die Bedienung.

Eine Übergabe beginnt mit `/easyspawners transfer Spieler` am angesehenen Spawner. Der Empfänger muss innerhalb von 60 Sekunden ebenfalls am Spawner `/easyspawners accept` eingeben. Stack, Loot und Guthaben gehen mit; alte Mitverwalter werden entfernt. `/easyspawners transfer cancel` zieht eigene offene Angebote zurück.

## Betrieb und Updates

Sichere Datenbank, Welten und Plugin-Daten gemeinsam. Ersetze bei gestopptem Server die passende JAR durch v0.5.2 und starte den Server. Fehlende Einträge in `config/gui.yml` und `config/messages.yml` werden ergänzt. Eigene Werte bleiben erhalten. Gegenüber v0.5.1 bleibt die Datenbank unverändert. Bei einem Wechsel von einer Version vor v0.5.0 braucht der Datenbanknutzer Rechte zum Anlegen der Tabelle `es_settings` und des Freigabeindex.

<!-- COMMAND-MIGRATION -->
Reload, Diagnose und Updates haben eigene Rechte; easyspawners.admin und die vorhandenen Rangbündel gewähren sie weiterhin, sofern kein ausdrückliches Einzelverbot vorliegt. update apply braucht immer confirm. Der bisherige Schalter update.bestaetigung-fuer-apply kann die Bestätigung nicht mehr abschalten.
<!-- /COMMAND-MIGRATION -->

Mit `/easyspawners update check` prüfst du auf Updates; `status` zeigt den Stand. `/easyspawners update apply confirm` legt die geprüfte JAR der laufenden Plattformvariante für den nächsten normalen Serverstart in Papers Update-Ordner. Die Einstellungen stehen in `update` in `config/general.yml`.

<!-- SHARED:readme-update-note -->
Lies vor einem Update den [Changelog](docs/index.html#/changelog). [Speicherung und Sicherungen](docs/index.html#/speicher) nennt die zusammengehörigen Daten; [Betrieb und Updates](docs/index.html#/betrieb) beschreibt Vorbereitung, Neustart und Wiederherstellung.
<!-- /SHARED:readme-update-note -->

## Nachlesen

Das [Online-Handbuch](https://thelightrixx.github.io/EasySpawners/) enthält dieselben Inhalte wie die lokale Datei.

<!-- SHARED:readme-help -->
Die lokale Datei [docs/index.html](docs/index.html) enthält Inhalte, Suche, Schriften und Beispiele. Sie funktioniert offline und lässt sich über den Browser drucken. Downloads und externe Referenzen brauchen eine Internetverbindung.

Direkt zu [Installation](docs/index.html#/installation), [Schnellstart](docs/index.html#/schnellstart), [Befehlen](docs/index.html#/befehle), [Berechtigungen](docs/index.html#/rechte), [Konfiguration](docs/index.html#/config-uebersicht), [Fehlerbehebung](docs/index.html#/fehlerbehebung) und [Entwicklung](docs/index.html#/projektstandard).
<!-- /SHARED:readme-help -->

## Download und eigener Build

Im [Release v0.5.2](https://github.com/thelightrixx/EasySpawners/releases/tag/v0.5.2) findest du die JARs und `SHA256SUMS.txt`. Prüfe den Hash der gewählten Datei vor der Installation.

<!-- SHARED:readme-build -->
Zum Bauen brauchst du JDK 25 oder neuer und Python ab 3.10. Unter Windows führt `build_all_jars.bat nobump ci` alle Prüfungen aus und stellt die Ergebnisse in `dist/` bereit. Maven wird gefunden oder als Version 3.9.11 heruntergeladen. Die [Entwicklungsanleitung](docs/index.html#/projektstandard) beschreibt auch den Build unter Linux und macOS. Ein Build erhöht keine Versionsnummer.
<!-- /SHARED:readme-build -->

## Lizenz

Plugin und Quellcode: [MIT](LICENSE). Die Lizenzhinweise der Handbuchschriften liegen unter [docs/licenses/](docs/licenses/). Die vollständigen Texte sind im [Handbuch](docs/index.html#/lizenz) auch offline enthalten.
