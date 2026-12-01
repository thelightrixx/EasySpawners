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
    private final Map<UUID, Offer> offers = new java.util.LinkedHashMap<>();
    private record Offer(UUID owner, de.lightrixx.easyspawners.model.SpawnerState state, long created) {}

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
                plugin.messages().send(sender, "help-ownership");
                return true;
            }
            if (action.equals("version")) {
                if (args.length != 1) { usage(sender, "/easyspawners version"); return true; }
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
            String permission = List.of("reload", "diagnostics", "update").contains(action)
                    ? "easyspawners." + action : admin ? "easyspawners.admin" : "easyspawners.use";
            if (!plugin.hasPermission(sender, permission)) {
                plugin.messages().send(sender, "no-permission");
                return true;
            }
            if (action.equals("reload")) {
                if (args.length != 1) { usage(sender, "/easyspawners reload"); return true; }
                plugin.reloadSettings(sender);
                return true;
            }
            if (action.equals("update")) {
                String operation = args.length > 1 ? args[1].toLowerCase(java.util.Locale.ROOT) : "status";
                if (operation.equals("check") && args.length == 2) plugin.checkUpdate(sender);
                else if (operation.equals("status") && args.length <= 2)
                    plugin.messages()
                            .send(
                                    sender,
                                    "update-status",
                                    Map.of("status", plugin.updates().status().text()));
                else if (operation.equals("apply")) {
                    if (args.length != 3 || !args[2].equalsIgnoreCase("confirm"))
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
                case "menu" -> {
                    if (!(sender instanceof Player player)) {
                        usage(sender, "Dieser Befehl benötigt einen Spieler.");
                        break;
                    }
                    String search =
                            String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length));
                    if (search.length() > 48
                            || search.codePoints().anyMatch(Character::isISOControl)) {
                        plugin.messages().send(player, "invalid-search");
                        break;
                    }
                    plugin.menus()
                            .openDirectory(
                                    player,
                                    de.lightrixx.easyspawners.model.SpawnerDirectory.Scope.OWNED,
                                    search,
                                    1);
                }
                case "name", "production" -> configure(sender, action, args, manager);
                case "list" -> {
                    UUID owner; int page;
                    if (sender instanceof Player player && (args.length == 1 || args.length == 2 && args[1].matches("[0-9]+"))) {
                        owner = player.getUniqueId(); page = args.length == 2 ? Integer.parseInt(args[1]) : 1;
                    } else {
                        if (!plugin.hasPermission(sender, "easyspawners.admin")) { plugin.messages().send(sender, "no-permission"); break; }
                        if (args.length < 2 || args.length > 3) { usage(sender, "/easyspawners list <Spieler|UUID> [Seite]"); break; }
                        var cached = Bukkit.getOfflinePlayerIfCached(args[1]);
                        owner = cached == null ? UUID.fromString(args[1]) : cached.getUniqueId();
                        page = args.length == 3 ? Integer.parseInt(args[2]) : 1;
                    }
                    if (page < 1 || page > 10000) throw new IllegalArgumentException("Seite 1–10000 erwartet.");
                    manager.owned(sender, owner, page);
                }
                case "transfer", "accept" -> handover(sender, action, args, manager);
                case "stats" -> plugin.messages().send(sender, "stats", manager.stats());
                case "diagnostics" -> {
                    if (args.length != 1) { usage(sender, "/easyspawners diagnostics"); break; }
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
                    if (action.equals("info")) {
                        plugin.messages()
                                .send(
                                        player,
                                        "info",
                                        Map.of(
                                                "name",
                                                entry.state.label().isEmpty()
                                                        ? entry.state.type()
                                                        : entry.state.label(),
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
                        plugin.messages()
                                .send(
                                        player,
                                        "production-info",
                                        Map.of(
                                                "capacity",
                                                manager.capacity(entry.state),
                                                "amount",
                                                entry.state.total(),
                                                "state",
                                                manager.productionText(entry.state),
                                                "rate",
                                                manager.hourlyValue(entry.state)));
                    } else {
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

    private void configure(
            CommandSender sender, String action, String[] args, SpawnerManager manager) {
        if (!(sender instanceof Player player)) {
            usage(sender, "Dieser Befehl benötigt einen Spieler am Spawner.");
            return;
        }
        if (!plugin.hasPermission(player, "easyspawners.configure")) {
            plugin.messages().send(player, "no-permission");
            return;
        }
        if (args.length < 2
                || action.equals("production")
                        && (args.length != 2
                                || !List.of("pause", "resume")
                                        .contains(args[1].toLowerCase(java.util.Locale.ROOT)))) {
            usage(
                    sender,
                    action.equals("production")
                            ? "/easyspawners production pause|resume"
                            : "/easyspawners name <Name|reset>");
            return;
        }
        var target = player.getTargetBlockExact(6);
        var entry = target == null ? null : manager.at(target);
        if (!manager.allowed(player, entry, true)) return;
        if (action.equals("production"))
            manager.configure(
                    player, entry, entry.state.label(), args[1].equalsIgnoreCase("pause"));
        else {
            String name = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length));
            if (name.equalsIgnoreCase("reset")) name = "";
            try {
                manager.configure(player, entry, name, entry.state.paused());
            } catch (IllegalArgumentException failure) {
                plugin.messages().send(player, "invalid-name");
            }
        }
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

    private void handover(CommandSender sender, String action, String[] args, SpawnerManager manager) {
        if (!(sender instanceof Player player)) { usage(sender, "Für eine Übergabe müssen beide Spieler am Spawner stehen."); return; }
        long now = System.nanoTime();
        offers.entrySet().removeIf(e -> now - e.getValue().created() > 60_000_000_000L);
        if (action.equals("transfer") && args.length == 2 && args[1].equalsIgnoreCase("cancel")) {
            offers.entrySet().removeIf(e -> e.getValue().owner().equals(player.getUniqueId()));
            plugin.messages().send(player, "handover-cancelled"); return;
        }
        if (action.equals("accept")) {
            if (args.length != 1) { usage(sender, "/easyspawners accept"); return; }
            Offer offer = offers.remove(player.getUniqueId());
            Player owner = offer == null ? null : Bukkit.getPlayer(offer.owner());
            var entry = offer == null ? null : manager.entry(offer.state().id());
            if (offer == null || owner == null || entry == null) { plugin.messages().send(player, "handover-invalid"); return; }
            manager.transferOwner(owner, player, entry, offer.state()); return;
        }
        if (args.length != 2) { usage(sender, "/easyspawners transfer <Spieler|cancel>"); return; }
        var block = player.getTargetBlockExact(6);
        var entry = block == null ? null : manager.at(block);
        if (!manager.allowed(player, entry, true) || !plugin.worldListener().canInteract(player, block)) return;
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null || target.equals(player) || !plugin.hasPermission(target, "easyspawners.use")) { plugin.messages().send(player, "handover-target"); return; }
        if (offers.containsKey(target.getUniqueId()) || offers.size() >= 128) { plugin.messages().send(player, "handover-busy"); return; }
        offers.entrySet().removeIf(e -> e.getValue().owner().equals(player.getUniqueId()));
        offers.put(target.getUniqueId(), new Offer(player.getUniqueId(), entry.state, now));
        plugin.messages().send(player, "handover-offered", Map.of("player", target.getName()));
        plugin.messages().send(target, "handover-offer", Map.of("player", player.getName(), "type", entry.state.type(), "count", entry.state.count()));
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
            choices.addAll(List.of("help", "version", "info", "trust", "untrust", "list", "transfer", "accept"));
            if (plugin.hasPermission(sender, "easyspawners.menu")) choices.add("menu");
            if (plugin.hasPermission(sender, "easyspawners.configure"))
                choices.addAll(List.of("name", "production"));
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
        } else if (args.length == 2
                && args[0].equals("production")
                && plugin.hasPermission(sender, "easyspawners.configure")) {
            choices.addAll(List.of("pause", "resume"));
        } else if (args.length == 2
                && args[0].equals("name")
                && plugin.hasPermission(sender, "easyspawners.configure")) {
            choices.add("reset");
        } else if (args.length == 2
                && args[0].equals("menu")
                && plugin.hasPermission(sender, "easyspawners.menu")) {
            choices.addAll(plugin.settings().types().keySet());
        } else if (args.length == 2 && List.of("give", "trust", "untrust", "transfer").contains(args[0])) {
            Bukkit.getOnlinePlayers().forEach(player -> choices.add(player.getName()));
            if (args[0].equals("transfer")) choices.add("cancel");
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
