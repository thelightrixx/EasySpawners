# Strukturabgleich mit PunishSystem

| Bereich | EasySpawners |
|---|---|
| Maven-Struktur | Parent + common + paper; genau eine installierbare Paper-JAR |
| Build-Konventionen | JDK 25, Release 21, UTF-8, zentrale Versionen und Plugin-Konfiguration |
| Bibliotheken | SLF4J, Hikari/MySQL, JUnit/Mockito, gefilterte Ressourcen und Service-Transformer |
| Paketierung | Private Bibliotheks-Namensräume, Manifest-Version, Prüfsummen |
| Lokale Werkzeuge | Batch-Einstieg, Maven-/JDK-Erkennung, Versionierung, JAR- und Dokumentsynchronität |
| Konfiguration | config/-Dateien, Standardergänzung, Kommentare, YAML-Validierung und Legacy-Migration |
| Sicherungen | Vorherige Konfigurationsstände, zwei Boot-Snapshots, atomarer Dateiersatz wo unterstützt |
| Bedienung | Rotes ES-Startbanner, Version/Diagnose, konfigurierbare Aliase und Rang-Bündel |
| Updates | Releasekanäle, Check/Status/Apply, SHA256 und Plugin-Metadaten, normaler Neustart |
| CI | Windows/Linux, zwei Paper-APIs, Fehlerberichte und verifizierte Artefakte |
| Releases und Website | Passende Git-Tags, Alpha-Prereleases und separater Pages-Workflow |
| Handbuch | Kopierte index.html als Vorlage; originales Layout, Schriften, Navigation, Suche, Theme, Codekopien, Inhaltsverzeichnis und Druck; EasySpawners-Inhalte und weißer Akzent |
| Repository | MIT, EditorConfig, Gitattributes und lokaler Arbeitsleitfaden |

Bewusste Anpassungen: Paper-only ohne Proxy- und Bridge-Module. Die aktuelle Version heißt exakt **v0.1.0-alpha**; Builds verändern sie nicht automatisch. Es werden keine fremden Veröffentlichungsrechte, Repository-Ziele oder automatischen EULA-Zustimmungen übernommen.

Spawner- und Economy-Funktionen sind eigenständig. PunishSystem bleibt unverändert. Das öffentliche Projekt liegt unter [thelightrixx/EasySpawners](https://github.com/thelightrixx/EasySpawners), das Handbuch auf [GitHub Pages](https://thelightrixx.github.io/EasySpawners/). Livetests mit Paper, echtem MySQL und EconomySystem stehen aus.
