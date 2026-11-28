# Changelog

## v0.1.0-alpha – 28.11.2026

Erster Alpha-Stand; Versionsbezeichnung ohne automatischen Datumszusatz.

- Standard-Spawner beim Chunkladen erkennen und virtualisieren; Naturspawner produzieren nach Abbau und Platzierung.
- Behutsamkeits-Abbau, Besitzer/Freigaben, manuelles Stacking und Schutzereignisse.
- Tickbasierte virtuelle Produktion, gewichteter Loot und skalierender Speicher.
- Inventar-GUI mit Seiten, Verkauf, Inventarentnahme und begrenzter Ausgabe.
- Öffentliche EconomyApi, 40/60-Provision und dauerhafte Transaktions-IDs.
- MySQL mit Revisionen, Chunk-Indizes, Instanz-Lease und Wiederherstellungsjournalen.
- Struktur an PunishSystem angeglichen: Maven-Parent, common/paper, zentrale Build- und Abhängigkeitsversionen, JDK 25 und Release 21.
- Startbanner, Versions-/Diagnosebefehle, konfigurierbare Aliase und Rang-Bündel.
- Konfigurationsdateien unter config/, fehlende Standards ergänzen, Legacy-Migration, atomarer Dateiersatz und Sicherungen.
- Updateprüfung nach Releasekanal, SHA256-/Metadatenprüfung und Vorbereitung für normalen Neustart.
- Build-/Versionswerkzeuge, JAR-Prüfung, Prüfsummen, API-Matrix, Release- und Pages-Workflows.
- Offline-Handbuch aus der kopierten PunishSystem-index.html mit originaler Navigation, Suche, Theme, Codekopien, Inhaltsverzeichnis und Druck; EasySpawners-Inhalte, weißer Akzent und Balancing-Rechner.
- Öffentliches GitHub-Repository, Pages-Handbuch und konfigurierte Release-Quelle.

Automatische SQL-Tests verwenden H2 im MySQL-Modus. Ein gemeinsamer Paper-/MySQL-/EconomySystem-Livetest wurde nicht durchgeführt. Eine gemessene Leistungszusage für große Netzwerke liegt nicht vor.
