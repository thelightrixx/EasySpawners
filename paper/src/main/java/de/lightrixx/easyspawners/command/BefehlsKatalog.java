package de.lightrixx.easyspawners.command;

import java.util.List;

/** Aus scripts/project.json erzeugt; mit sync-standard.py aktualisieren. */
public final class BefehlsKatalog {
    private BefehlsKatalog() { }
    public static final String WURZEL = "easyspawners";
    public static final List<FamilienBefehle.Eintrag> EINTRAEGE = List.of(
            new FamilienBefehle.Eintrag("help", "help [Seite]", List.of("easyspawners.help"), List.of(), false, 0, 1, List.of("help"), List.of("hilfe")),
            new FamilienBefehle.Eintrag("version", "version", List.of("easyspawners.version"), List.of(), false, 0, 0, List.of("version"), List.of()),
            new FamilienBefehle.Eintrag("info", "info", List.of("easyspawners.use"), List.of(), true, 0, 0, List.of("info"), List.of()),
            new FamilienBefehle.Eintrag("menu", "menu [Suche ...]", List.of("easyspawners.use", "easyspawners.menu"), List.of(), true, 0, 48, List.of("menu"), List.of()),
            new FamilienBefehle.Eintrag("name", "name <Name ...|reset>", List.of("easyspawners.use", "easyspawners.configure"), List.of(), true, 1, 32, List.of("name"), List.of()),
            new FamilienBefehle.Eintrag("production", "production <pause|resume>", List.of("easyspawners.use", "easyspawners.configure"), List.of(), true, 1, 1, List.of("production"), List.of()),
            new FamilienBefehle.Eintrag("trust", "trust <Spieler>", List.of("easyspawners.use"), List.of(), true, 1, 1, List.of("trust"), List.of()),
            new FamilienBefehle.Eintrag("untrust", "untrust <Spieler>", List.of("easyspawners.use"), List.of(), true, 1, 1, List.of("untrust"), List.of()),
            new FamilienBefehle.Eintrag("list", "list [Spieler|UUID] [Seite]", List.of("easyspawners.use"), List.of(), false, 0, 2, List.of("list"), List.of()),
            new FamilienBefehle.Eintrag("transfer", "transfer <Spieler|cancel>", List.of("easyspawners.use"), List.of(), true, 1, 1, List.of("transfer"), List.of()),
            new FamilienBefehle.Eintrag("accept", "accept", List.of("easyspawners.use"), List.of(), true, 0, 0, List.of("accept"), List.of()),
            new FamilienBefehle.Eintrag("give", "give <Spieler> <Typ> [Anzahl]", List.of("easyspawners.admin"), List.of(), false, 2, 3, List.of("give"), List.of()),
            new FamilienBefehle.Eintrag("stats", "stats", List.of("easyspawners.admin"), List.of(), false, 0, 0, List.of("stats"), List.of()),
            new FamilienBefehle.Eintrag("transactions", "transactions", List.of("easyspawners.admin"), List.of(), false, 0, 0, List.of("transactions"), List.of()),
            new FamilienBefehle.Eintrag("resolve", "resolve <ID> <accept|rollback> confirm", List.of("easyspawners.admin"), List.of(), false, 3, 3, List.of("resolve"), List.of()),
            new FamilienBefehle.Eintrag("reload", "reload", List.of("easyspawners.reload"), List.of(), false, 0, 0, List.of("reload"), List.of()),
            new FamilienBefehle.Eintrag("diagnostics", "diagnostics", List.of("easyspawners.diagnostics"), List.of(), false, 0, 0, List.of("diagnostics"), List.of()),
            new FamilienBefehle.Eintrag("update", "update [status|check|apply confirm]", List.of("easyspawners.update"), List.of(), false, 0, 2, List.of("update"), List.of()));
}
