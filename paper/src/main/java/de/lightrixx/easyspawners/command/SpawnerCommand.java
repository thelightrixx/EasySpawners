package de.lightrixx.easyspawners.command;

import de.lightrixx.easyspawners.EasySpawnersPlugin;
import de.lightrixx.easyspawners.service.SpawnerManager;
import de.lightrixx.easyspawners.world.InventoryDelivery;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class SpawnerCommand implements CommandExecutor, TabCompleter {
    private final EasySpawnersPlugin plugin;

    public SpawnerCommand(EasySpawnersPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(
            @NotNull CommandSender sender,
            @NotNull Command command,
            @NotNull String label,
            String @NotNull [] args) {
        String action = args.length == 0 ? "help" : args[0].toLowerCase(java.util.Locale.ROOT);
        try {
            if (action.equals("help")) {
                for (String line : plugin.settings().messages().getStringList("help"))
                    sender.sendMessage(plugin.messages().render(line, Map.of()));
                return true;
            }
            if (action.equals("version")) {
                if (!plugin.hasPermission(sender, "easyspawners.version")) {
                    plugin.messages().send(sender, "no-permission");
                    return true;
                }
                plugin.messages()
                        .send(
                                sender,
                                "version",
                                Map.of(
                                        "version",
                                        plugin.version(),
                                        "paper",
                                        Bukkit.getMinecraftVersion(),
                                        "java",
                                        Runtime.version().feature(),
                                        "common",
                                        String.valueOf(plugin.commonVersion())));
                return true;
            }
            boolean admin =
                    List.of(
                                    "give",
                                    "reload",
                                    "stats",
                                    "transactions",
                                    "resolve",
                                    "diagnostics",
                                    "update")
                            .contains(action);
            if (!plugin.hasPermission(sender, admin ? "easyspawners.admin" : "easyspawners.use")) {
                plugin.messages().send(sender, "no-permission");
                return true;
            }
            if (action.equals("reload")) {
                plugin.reloadSettings(sender);
                return true;
            }
            if (action.equals("update")) {
                String operation = args.length > 1 ? args[1] : "status";
                if (operation.equals("check")) plugin.checkUpdate(sender);
                else if (operation.equals("status"))
                    plugin.messages()
                            .send(
                                    sender,
                                    "update-status",
                                    Map.of("status", plugin.updates().status().text()));
                else if (operation.equals("apply")) {
                    if (plugin.settings().update().confirmation()
                            && (args.length != 3 || !args[2].equals("confirm")))
                        plugin.messages().send(sender, "update-confirm");
                    else plugin.stageUpdate(sender);
                } else usage(sender, "/easyspawners update check|status|apply confirm");
                return true;
            }
            SpawnerManager manager = plugin.manager();
            if (manager == null) {
                plugin.messages().send(sender, "not-ready");
                return true;
            }
            switch (action) {
                case "stats" -> plugin.messages().send(sender, "stats", manager.stats());
                case "diagnostics" -> {
                    plugin.messages().send(sender, "stats", manager.stats());
                    plugin.messages()
                            .send(
                                    sender,
                                    "diagnostics",
                                    Map.of(
                                            "details",
                                            "Paper "
                                                    + Bukkit.getMinecraftVersion()
                                                    + " · Java "
                                                    + Runtime.version().feature()
                                                    + " · Instanz "
                                                    + plugin.settings().instanceId()
                                                    + " · Profile "
                                                    + plugin.settings().types().size()
                                                    + " · Common "
                                                    + plugin.commonVersion()
                                                    + " · Update "
                                                    + plugin.updates().status().text()));
                }
                case "give" -> give(sender, args);
                case "transactions" -> {
                    for (var transfer : manager.transfers())
                        line(
                                sender,
                                transfer.id()
                                        + " · "
                                        + transfer.operation()
                                        + " · "
                                        + transfer.description()
                                        + " · "
                                        + (transfer.before() == null
                                                ? transfer.after().position()
                                                : transfer.before().position()));
                    for (UUID sale : manager.sales())
                        line(sender, sale + " · Auszahlung offen; automatischer Retry aktiv");
                    if (manager.transfers().isEmpty() && manager.sales().isEmpty())
                        line(sender, "Keine offenen Vorgänge.");
                }
                case "resolve" -> {
                    if (args.length != 4
                            || !List.of("accept", "rollback").contains(args[2])
                            || !args[3].equals("confirm")) {
                        usage(
                                sender,
                                "/easyspawners resolve <Item-Vorgangs-ID> accept|rollback confirm");
                        break;
                    }
                    UUID id = UUID.fromString(args[1]);
                    manager.resolve(
                            id,
                            args[2].equals("accept"),
                            ok -> {
                                line(
                                        sender,
                                        ok
                                                ? "Vorgang nach manueller Prüfung abgeschlossen."
                                                : "Vorgang nicht gefunden, beschäftigt, Chunk nicht geladen oder Zielblock verändert.");
                                if (ok)
                                    plugin.getSLF4JLogger()
                                            .warn(
                                                    "{} hat Item-Vorgang {} mit {} manuell abgeschlossen.",
                                                    sender.getName(),
                                                    id,
                                                    args[2]);
                            });
                }
                case "info", "trust", "untrust" -> {
                    if (!(sender instanceof Player player)) {
                        usage(sender, "Dieser Befehl benötigt einen Spieler am Spawner.");
                        break;
                    }
                    var block = player.getTargetBlockExact(6);
                    var entry = block == null ? null : manager.at(block);
                    if (!manager.allowed(player, entry, !action.equals("info"))) break;
                    if (!plugin.worldListener().canInteract(player, block)) break;
                    if (action.equals("info"))
                        plugin.messages()
                                .send(
                                        player,
                                        "info",
                                        Map.of(
                                                "type",
                                                entry.state.type(),
                                                "count",
                                                entry.state.count(),
                                                "owner",
                                                entry.state.owner() == null
                                                        ? "Naturspawner"
                                                        : entry.state.ownerName(),
                                                "amount",
                                                entry.state.total(),
                                                "value",
                                                manager.value(entry)));
                    else {
                        if (args.length != 2) {
                            usage(sender, "/easyspawners " + action + " <Spieler|UUID>");
                            break;
                        }
                        UUID target;
                        var online = Bukkit.getPlayerExact(args[1]);
                        if (online != null) target = online.getUniqueId();
                        else {
                            var cached = Bukkit.getOfflinePlayerIfCached(args[1]);
                            target =
                                    cached == null
                                            ? UUID.fromString(args[1])
                                            : cached.getUniqueId();
                        }
                        manager.trust(player, entry, target, action.equals("trust"));
                    }
                }
                default -> usage(sender, "/easyspawners help");
            }
        } catch (IllegalArgumentException failure) {
            usage(sender, "Ungültige Eingabe. /easyspawners help");
        }
        return true;
    }

    private void give(CommandSender sender, String[] args) {
        if (args.length < 3 || args.length > 4) {
            usage(sender, "/easyspawners give <Spieler> <Typ> [Anzahl]");
            return;
        }
        var target = Bukkit.getPlayerExact(args[1]);
        if (target == null || !plugin.settings().types().containsKey(args[2]))
            throw new IllegalArgumentException("Spieler/Typ unbekannt.");
        int amount = args.length == 4 ? Integer.parseInt(args[3]) : 1;
        if (amount < 1 || amount > 2304)
            throw new IllegalArgumentException("Menge außerhalb des Bereichs.");
        var pattern = plugin.items().item(args[2], 1);
        var plan = InventoryDelivery.planItems(target, pattern, amount);
        if (!plan.complete() || !plan.apply(target)) {
            plugin.messages().send(sender, "inventory-full");
            return;
        }
        plugin.messages()
                .send(sender, "given", Map.of("amount", amount, "player", target.getName()));
        plugin.getSLF4JLogger()
                .info(
                        "{} gab {} {} an {} aus.",
                        sender.getName(),
                        amount,
                        args[2],
                        target.getName());
    }

    private void usage(CommandSender sender, String value) {
        plugin.messages().send(sender, "usage", Map.of("usage", value));
    }

    private void line(CommandSender sender, String value) {
        plugin.messages().send(sender, "admin-line", Map.of("text", value));
    }

    @Override
    public List<String> onTabComplete(
            @NotNull CommandSender sender,
            @NotNull Command command,
            @NotNull String alias,
            String @NotNull [] args) {
        var choices = new ArrayList<String>();
        if (args.length == 1) {
            choices.addAll(List.of("help", "version", "info", "trust", "untrust"));
            if (plugin.hasPermission(sender, "easyspawners.admin"))
                choices.addAll(
                        List.of(
                                "give",
                                "reload",
                                "stats",
                                "transactions",
                                "resolve",
                                "diagnostics",
                                "update"));
        } else if (args.length == 2 && List.of("give", "trust", "untrust").contains(args[0])) {
            Bukkit.getOnlinePlayers().forEach(player -> choices.add(player.getName()));
        } else if (args.length == 3
                && args[0].equals("give")
                && plugin.hasPermission(sender, "easyspawners.admin"))
            choices.addAll(plugin.settings().types().keySet());
        else if (args.length == 2
                && args[0].equals("update")
                && plugin.hasPermission(sender, "easyspawners.admin"))
            choices.addAll(List.of("check", "status", "apply"));
        else if (args.length == 3
                && args[0].equals("update")
                && args[1].equals("apply")
                && plugin.hasPermission(sender, "easyspawners.admin")) choices.add("confirm");
        else if (args.length == 3
                && args[0].equals("resolve")
                && plugin.hasPermission(sender, "easyspawners.admin"))
            choices.addAll(List.of("accept", "rollback"));
        else if (args.length == 4
                && args[0].equals("resolve")
                && plugin.hasPermission(sender, "easyspawners.admin")) choices.add("confirm");
        String partial =
                args.length == 0 ? "" : args[args.length - 1].toLowerCase(java.util.Locale.ROOT);
        return choices.stream()
                .filter(choice -> choice.toLowerCase(java.util.Locale.ROOT).startsWith(partial))
                .sorted()
                .toList();
    }
}
