# EasySpawners – Architektur

Ein Maven-Parent mit `common` und `paper`, eine installierbare Paper-JAR. JDK 25 baut wie bei PunishSystem auf Compiler-Ziel 21; Paper 26.x benötigt unabhängig davon Java 25. Paketbasis `de.lightrixx.easyspawners`. Struktur und Qualitätsmaßstab folgen PunishSystem; dessen fachliche Funktionen wurden nicht übernommen.

`common` enthält Modell, Produktion, Verkaufsplanung, SQL, Economy-Vertrag und allgemeine Konfigurations-/Versions-/Updatewerkzeuge. Es importiert weder Bukkit noch Paper oder Adventure. `paper` enthält den Plugin-Einstieg und alle Minecraft-Adapter. Die Parent-POM verwaltet Bibliotheks- und Build-Pluginversionen zentral. Common wird in die Paper-JAR eingebettet; es ist kein zweites Serverplugin.

| Paket | Verantwortung |
|---|---|
| `model` | Unveränderliche Zustände, Positionen, Lootprofile und Journale |
| `service` | Tickbasierte Produktion, Verkaufsplanung und -verarbeitung, Runtime-/Chunk-Index |
| `storage` | Begrenzter I/O-Executor, versionierte Snapshots, normalisierte MySQL-Tabellen, Lease |
| `economy` | Ausschließlich öffentliche idempotente EconomyApi |
| `world` | PDC, Vanilla-Erkennung, Platzierung/Abbau, Inventarplanung, Schutzereignisse |
| `gui` | Inventar-Holder, Seiten, Anzeige und Service-Aufrufe |
| `command` | Hilfe, Freigaben, Diagnostik und administrative Wiederherstellung |
| `core` | Validierte Konfiguration, Instanzidentität und Adventure-Texte |

## Thread- und Zustandsvertrag

Minecraft-Welt, Spieler, Inventare, GUI und Laufzeit-Indizes werden ausschließlich auf dem Serverthread verwendet. Ein zentraler Tickauftrag lädt begrenzt Chunks, berechnet einmal pro Sekunde aktive Spawner über benachbarte Chunk-Indizes und löst Sammelspeicherungen aus. Es existiert kein Scheduler pro logischem Spawner. Profilraten und Preisindizes sind vorberechnet. Es gibt keine Abfragen der gesamten Welt und kein Chunk-Forceloading.

Die I/O-Queue hat eine feste Obergrenze und genau einen Worker. Auch abgewiesene und fehlgeschlagene Aufgaben schließen ihr Future ab. Die EconomyApi wird asynchron verkettet; kein Future wird auf dem Serverthread blockierend abgewartet. Beim Stoppen werden neue Rückmeldungen unterbunden und bereits angenommene Speicheraufträge kontrolliert abgearbeitet.

Der Update-Dienst besitzt einen eigenen begrenzten Netzwerk-Worker. Downloads haben Zeit- und Größenlimits. Releasekanal, SHA256 und Plugin-Metadaten werden geprüft; eine Datei wird ausschließlich für den nächsten normalen Neustart vorbereitet. Ohne eingerichteten Repository-Slug erfolgt keine Netzwerkanfrage.

## Konfiguration und Wartung

Die fünf Vorlagen liegen in `paper/src/main/resources/config/`. Der Loader bereitet zunächst den gesamten Satz vor, ergänzt fehlende Schlüssel im YAML-Baum und prüft anschließend die fachlichen Werte. Eigene Werte, Listen und unbekannte Schlüssel bleiben erhalten. Änderungen erhalten Sicherungen und werden über temporäre Dateien ausgetauscht. Legacy-Quelldateien werden erst nach erfolgreichem Schreiben umbenannt. Gleichzeitige Änderungen an Quellen werden vor dem Schreiben abgewiesen. Der Dateisatz ist keine dateisystemübergreifende atomare Transaktion; bei Schreibfehlern bleiben die Laufzeitwerte bisherig und Sicherungen verfügbar.

Start-Snapshots halten zwei Konfigurationsgenerationen. Versionen stehen im Maven-Parent, in den Modul-Parents, den gefilterten Plugin-Metadaten und dem Implementation-Version-Manifest. Build- und Dokumentationsprüfung kontrollieren die Synchronität. Der lokale Build ändert die Version nie automatisch.

Rang-Bündel erweitern EasySpawners-Permissions; eine explizite Verweigerung geht vor. Besitz und Freigaben bleiben davon unabhängig. Konfigurierbare Aliase delegieren an denselben Executor wie der Hauptbefehl; belegte Namen werden übersprungen. Ein erfolgreicher Reload registriert die Aliase neu.

Jeder geladene Spawner hält einen aktuellen und einen zuletzt bestätigten unveränderlichen Zustand. Änderungen vergleichen die erwartete Datenbankrevision. Während eines Speichervorgangs ist der betreffende Spawner gesperrt. Bei einem Fehler bleibt er bis zum Datenabgleich gesperrt. Normale Produktion wird in Checkpoints gesammelt; kritische Übergaben werden vor der sichtbaren Ausgabe dauerhaft vorbereitet.

## Produktion und Eigentum

Ein ownerloser Naturspawner produziert nicht. Nach Platzierung gilt der platzierende Spieler als Besitzer. Jeder Spieler außer Zuschauern im Radius kann die Produktion aktivieren. Der Zähler schreitet in Server-Ticks fort; Wandzeit und Offline-Zeit erzeugen keinen Ertrag. Zufällige Ausgabecycle halten sich an konfigurierbare Min-/Max-Intervalle. Ein Bruchteilszähler verhindert, dass niedrige Raten oder große Stacks durch wiederholtes Abrunden benachteiligt werden.

Der Zielgeldwert geteilt durch den gewichteten mittleren Stückpreis bestimmt die erwartete Itemrate. Die Kapazität ist ungefähr Itemrate × Speicherstunden × enthaltene Spawner. Voller Speicher pausiert den Zähler; er erzeugt nach Entnahme keine nachträgliche Produktion für die volle Zeit.

Freigaben und Lagerbestand gehören dem platzierten Stack. Gleichartige Spawner-Items lassen sich hinzufügen. Eine Teilentnahme erhält das Eigentum und die Freigaben des verbleibenden Blocks. Beim späteren Neuplatzieren eines entnommenen leeren Spawners beginnt ein neues Eigentum. Alle normalen Abbauvorgänge benötigen leeren Lootspeicher und Behutsamkeit.

## Verkaufsprotokoll

1. Aktuellen Loot und Stückpreise prüfen, Gesamtwert und feste Teilbeträge berechnen.
2. In einer MySQL-Transaktion den Loot reservieren und Auftrag plus Teilzahlungs-IDs speichern.
3. Nacheinander `EconomyApi.erstatten` mit den gespeicherten IDs ausführen.
4. `OK` und `DUPLIKAT` bestätigen dieselbe Teilzahlung; den Fortschritt speichern.
5. Erst nach allen Bestätigungen den Gesamtauftrag abschließen.

Unbekannte API-Ergebnisse/Exceptions bleiben wiederholbar offen. Eine eindeutige Ablehnung vor der ersten Teilzahlung stellt den Loot wieder her. Nach einer Teilzahlung wird der Rest weiterverfolgt. Preise, Provision und Empfänger werden bei einem Retry nicht neu berechnet. Ein Auftrag sperrt seinen Spawner bis zum Abschluss; dadurch gibt es keine konkurrierenden Verkäufe desselben Bestands.

## Physische Übergaben

Eine MySQL-Transaktion und ein Bukkit-Inventar- oder Weltzugriff können nicht atomar gemeinsam committen. Das Übergabejournal enthält deshalb Vorher-/Nachher-Zustand, UUID, Spieler, Aktion und Beschreibung. Nach dem Datenbank-Prepare wird auf dem Serverthread erneut geprüft: Spieler online, Entfernung, Rechte, Blockidentität, Inventar und Schutzereignis. Die Ausgabe wird genau einmal versucht und anschließend bestätigt. Ein unklarer Verlauf bleibt gesperrt zur manuellen Prüfung. Die Wiederherstellung bestätigt oder verwirft den Übergang und gleicht nur den erwarteten Spawner-Block ab.

Das virtuelle GUI-Inventar ist vollständig schreibgeschützt und über einen eigenen `InventoryHolder` identifiziert. Entnahmen reservieren nur passend geplante Mengen und prüfen vor Anwendung den unveränderten Inventarinhalt. Droppen begrenzt die Zahl physischer Itemstacks. Partielle Ausgaben nach einem fremden Event-Abbruch bleiben als unklarer Vorgang zur Prüfung erhalten.

## Grenzen der Verifikation

Automatisierte SQL-Tests laufen im H2-MySQL-Modus. Die JAR wird gegen die Ziel-API 26.3 kompiliert und zusätzlich gegen 26.1.2 geprüft. Echte Paper-Ereignisse, Claim-Plugins, MySQL-Treiberverbindungen und das konkret installierte EconomySystem benötigen einen isolierten Livetest. Die aktuelle EconomySystem-Metadatei setzt 26.3 voraus; ältere Paper-Versionen sind deshalb noch keine bestätigten Laufzeitziele.
