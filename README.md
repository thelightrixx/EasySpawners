# EasySpawners v0.3.1

EasySpawners macht normale Minecraft-Spawner zu einer Einnahmequelle ohne physische Mobs. Spieler bauen Naturspawner mit Behutsamkeit ab, platzieren sie an ihrem Standort und fassen gleiche Typen zu einem Stack zusammen. Der erzeugte Loot bleibt zunächst virtuell und lässt sich im Menü verkaufen oder als Item entnehmen.

## Einrichten

Du brauchst **EconomySystem mit öffentlicher EconomyApi** und eine **MySQL-Datenbank**. Andere Economy-Plugins und Vault ersetzen diese Anbindung nicht.

| Server | Java | JAR-Endung |
|---|---|---|
| Paper/Purpur 1.21.8 | 21 | `paper-1.21.jar` |
| Paper/Purpur 26.1 | 25 | `paper.jar` |

Installiere genau eine Variante. Auch EconomySystem muss zu deiner Serverversion passen. Folia wird nicht unterstützt. Trage nach dem ersten Start die Datenbankverbindung in `plugins/EasySpawners/config/general.yml` ein und starte neu. Jeder Server braucht eine eigene Instanzkennung. `/easyspawners diagnostics` hilft bei der Prüfung.

## Im Spiel

Rechtsklick öffnet das Spawner-Menü. Gleiche Spawner-Items vergrößern den Stack; produziert wird nur bei geladenem Chunk und einem Spieler in Reichweite. Es gibt keine Offline-Nachberechnung.

Mit `/easyspawners trust <Spieler>` gibst du den angesehenen Spawner frei. Mitverwalter können unter anderem verkaufen und leere Spawner abbauen. Verkaufserlöse werden zwischen ihnen und dem Besitzer aufgeteilt. [Freigaben und Auszahlungen](docs/index.html#/permissions) beschreiben die Einzelheiten.

Mit `/easyspawners list [Seite]` findest du deine gespeicherten Spawner auch in ungeladenen Chunks. Koordinaten und Ladezustand helfen beim Wiederfinden; die Liste lädt keine Chunks und holt keine Produktion nach.

Eine Übergabe beginnt mit `/easyspawners transfer Spieler` am angesehenen Spawner. Der Empfänger muss innerhalb von 60 Sekunden ebenfalls am Spawner `/easyspawners accept` eingeben. Stack, Loot und Guthaben gehen mit; alte Mitverwalter werden entfernt. `/easyspawners transfer cancel` zieht eigene offene Angebote zurück.

Beim Start erscheint ein bernsteinfarbenes Banner mit Pluginversion und Plattform.

## Nachlesen

Im [Handbuch](https://thelightrixx.github.io/EasySpawners/) findest du [Installation](docs/index.html#/installation), [erste Schritte](docs/index.html#/schnellstart), [Befehle](docs/index.html#/befehle) und [Sicherungen](docs/index.html#/betrieb). `docs/index.html` funktioniert auch offline.

Prüfe vor dem Einsatz das Zusammenspiel mit deiner EconomySystem-Version, MySQL und vorhandenen Claim-Plugins auf einem getrennten Server. Die automatisierten Tests decken diese vollständige Installation nicht ab.

## Download und eigener Build

Im [Release v0.3.1](https://github.com/thelightrixx/EasySpawners/releases/tag/v0.3.1) findest du die JARs und `SHA256SUMS.txt`. Prüfe den Hash der gewählten Datei vor der Installation.

Zum Bauen brauchst du JDK 25 oder neuer und Python ab 3.10. Unter Windows führt `build_all_jars.bat nobump ci` alle Prüfungen aus und stellt die Ergebnisse in `dist/` bereit. Maven wird gefunden oder als Version 3.9.11 heruntergeladen. Die [Entwicklungsanleitung](docs/index.html#/projektstandard) beschreibt auch den Build unter Linux und macOS. Ein Build erhöht keine Versionsnummer.

## Lizenz

Plugin und Quellcode: [MIT](LICENSE). Die Lizenzhinweise der Handbuchschriften liegen unter [docs/licenses/](docs/licenses/).
