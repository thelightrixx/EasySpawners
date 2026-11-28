# EasySpawners v0.1.0-alpha

Money-Spawner für **Paper 26.x** mit virtuellem Loot, manuellem Stacking, Inventar-GUI und direkter Anbindung an [EconomySystem](https://github.com/minefalo/EconomySystem). Entwickelt von **lightrixx**.

Projektaufbau, Build-Konventionen, Wartungsfunktionen und Handbuch folgen dem benachbarten PunishSystem. Die fachliche Funktion ist eigenständig. **Die Version lautet exakt v0.1.0-alpha**, ohne automatisch angehängte Buildnummer.

| Einstieg | Inhalt |
|---|---|
| [Online-Handbuch](https://thelightrixx.github.io/EasySpawners/) · [Offline-HTML](docs/index.html) | Einrichtung, Spielerbedienung, alle Konfigurationen, Befehle, Rechte, Balancing und Betrieb |
| [Architektur](docs/ARCHITEKTUR.md) | Modulgrenzen, Threads, Zustands- und Transaktionsvertrag |
| [Referenzabgleich](docs/REFERENZABGLEICH.md) | Angleichung an PunishSystem |
| [Changelog](docs/CHANGELOG.md) | Änderungen des Alpha-Stands |

Das Handbuch basiert auf der kopierten `index.html` von PunishSystem: Layout, Schriften, Navigation, Suche, Inhaltsverzeichnis und Druckansicht sind übernommen. Inhalte und Rechenhilfe beschreiben EasySpawners; der Akzent ist Weiß. Die HTML-Datei ist vollständig offline nutzbar.

## Voraussetzungen

- Paper **26.3** als Hauptziel, **Java 25**.
- EconomySystem mit öffentlicher `EconomyApi` und idempotentem `erstatten` mit Transaktions-ID.
- MySQL mit eigener Datenbank, Benutzer und Passwort.
- Zum Bauen JDK 25, Maven 3.9.x und Python 3 für das Handbuch.

Zusätzliche Compile-Prüfung gegen Paper 26.1.2; die tatsächlich installierte EconomySystem-Version kann eine höhere Paper-Version voraussetzen. Reale Laufzeitkompatibilität ist separat zu testen.

## Installation

1. Die Paper-JAR aus `dist/` und EconomySystem in `plugins/` ablegen.
2. Einmal starten, dann `plugins/EasySpawners/config/general.yml` unter `speicher.mysql` konfigurieren.
3. Regulär neu starten und `/easyspawners diagnostics` prüfen.

## Funktionen

- Neue und vorhandene Standard-Spawner beim Chunkladen erkennen; Naturspawner produzieren erst nach Abbau und Platzierung.
- Behutsamkeits-Spitzhacke, Besitzer/Freigaben und manuelles Stacking gleicher Typen bis standardmäßig 64.
- Produktion nur bei geladenem Chunk und Spieler im Aktivierungsradius; kein Offline-Ertrag.
- 54-Slot-GUI mit Lootseiten, Verkauf, Inventarentnahme und begrenztem Auswerfen.
- Besitzer verkauft: 100 %. Mitverwalter verkauft: 40 % an ihn, 60 % an den Besitzer.
- MySQL mit Revisionen, Instanz-Lease und dauerhaften Verkaufs-/Übergabejournalen.
- Konfigurationsabgleich, Migration, Sicherungen, Aliase, Rang-Bündel, Versions-/Diagnosebefehle und Updateprüfung.

Startwert: **9 Spielgeld je Spawner und aktiver Stunde**, etwa 60 Rotten Flesh bei 0,15 Stückpreis. Ein 64er-Stack ergibt rechnerisch 576 pro Stunde. Das Verhältnis zur aktiven Serverwirtschaft muss noch gemessen werden. Speicher: etwa acht aktive Stunden pro Einzelspawner. Werte sind konfigurierbar.

## Projekt und Build

```text
common/   Fachmodell, Produktion, SQL, Economy-Vertrag, Versions-/Konfigurationswerkzeuge
paper/    Plugin, Paper-Ereignisse, GUI, Befehle und Ressourcen
scripts/  Build, Versionierung, JAR-Prüfung, Handbuch und Testserver
docs/     Handbuchquellen und eigenständige index.html
```

```powershell
.\build_all_jars.bat nobump
# Alternativ:
.\scripts\build.ps1
# Abhängigkeiten bereits vorhanden:
.\scripts\build.ps1 -Offline
```

JDK 25 baut wie bei PunishSystem auf Java-Bytecode-Ziel 21. Das ändert die Java-Anforderung des Paper-Servers nicht. Maven-Versionen sind zentral verwaltet; der Shade-Schritt isoliert Hikari und MySQL einschließlich Service-Dateien.

Ergebnisse:

- `paper/target/EasySpawners-v0.1.0-alpha-paper.jar`
- `dist/EasySpawners-v0.1.0-alpha-paper.jar` und `SHA256SUMS.txt`
- `EasySpawners-v0.1.0-alpha-(paper).jar` in der Projektwurzel

Builds ändern die Version nie implizit. `scripts/bump-build.ps1` synchronisiert bei ausdrücklicher Angabe POMs, README, Changelog und Handbuch. `build_all_jars.bat` versteht `nobump`, `ci`, `skiptests` und `offline`.

```powershell
python scripts/render-docs.py
python scripts/render-docs.py --check
.\scripts\verify-project.ps1
```

## Konfiguration und Befehle

Die Ressourcen liegen in `paper/src/main/resources/config/`, Serverdateien in `plugins/EasySpawners/config/`. Fehlende Standards werden ergänzt, vorhandene Werte und Listen erhalten. Alte Root-Konfigurationen werden mit Sicherungen übernommen.

`/easyspawners` bietet `help`, `version`, `info`, `trust`, `untrust`, `give`, `reload`, `stats`, `diagnostics`, `transactions`, `resolve` und `update`. Zusätzliche Befehlsnamen stehen in `commands.yml`. Besitzprüfungen werden durch Adminrechte nicht umgangen.

## Verifikation und Veröffentlichung

JUnit prüft Fachlogik, Recovery, MySQL-Journale im H2-MySQL-Modus, Konfigurationsmigration, Versionen und Updates. Die Build-Prüfung kontrolliert Version, Modulgrenzen, Handbuch, JAR-Inhalte, Bytecode und isolierten JDBC-Treiber. CI ist für Windows/Linux und die APIs 26.3 sowie 26.1.2 vorbereitet.

Der gemeinsame Livetest mit Paper, echtem MySQL, EconomySystem und Claim-Plugins steht aus. Ein gemessener Lasttest für große Netzwerke liegt nicht vor.

Quellcode: [thelightrixx/EasySpawners](https://github.com/thelightrixx/EasySpawners). Downloads: [GitHub Releases](https://github.com/thelightrixx/EasySpawners/releases). Alpha-Versionen sind Prereleases. Das [Online-Handbuch](https://thelightrixx.github.io/EasySpawners/) wird über den eigenen Pages-Workflow veröffentlicht. Die Updatequelle ist auf dieses Repository eingestellt und bleibt für bestehende Installationen individuell konfigurierbar.

MIT-Lizenz: [LICENSE](LICENSE). Eingebettete Handbuchschriften: [SIL OFL](docs/licenses/).
