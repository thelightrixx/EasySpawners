package de.lightrixx.easyspawners.command;

import de.lightrixx.easyspawners.EasySpawnersPlugin;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

public final class CommandRegistration implements AutoCloseable {
    private final EasySpawnersPlugin plugin;
    private final List<Command> registered = new ArrayList<>();

    public CommandRegistration(EasySpawnersPlugin plugin, TabExecutor executor) {
        this.plugin = plugin;
        for (String action : List.of("root", "version", "reload", "diagnostics", "update")) {
            for (String alias : plugin.settings().commands().getStringList("aliases." + action)) {
                var map = plugin.getServer().getCommandMap();
                Command existing = map.getCommand(alias);
                if (existing != null) {
                    // Ältere Konfigurationen führen auch die inzwischen festen Hauptaliase auf.
                    if (action.equals("root") && existing == plugin.getCommand("easyspawners"))
                        continue;
                    plugin.getSLF4JLogger()
                            .warn(
                                    "Befehlsalias {} ist bereits belegt und wird nicht übernommen.",
                                    alias);
                    continue;
                }
                Command delegate =
                        new Command(alias) {
                            private String[] arguments(String[] args) {
                                if (action.equals("root")) return args;
                                String[] result = new String[args.length + 1];
                                result[0] = action;
                                System.arraycopy(args, 0, result, 1, args.length);
                                return result;
                            }

                            @Override
                            public boolean execute(
                                    @NotNull CommandSender sender,
                                    @NotNull String label,
                                    String @NotNull [] args) {
                                return executor.onCommand(sender, this, label, arguments(args));
                            }

                            @Override
                            public @NotNull List<String> tabComplete(
                                    @NotNull CommandSender sender,
                                    @NotNull String label,
                                    String @NotNull [] args) {
                                return executor.onTabComplete(sender, this, label, arguments(args));
                            }
                        };
                map.register("easyspawners", delegate);
                registered.add(delegate);
            }
        }
    }

    @Override
    public void close() {
        var map = plugin.getServer().getCommandMap();
        for (Command command : registered) command.unregister(map);
        map.getKnownCommands().entrySet().removeIf(entry -> registered.contains(entry.getValue()));
        registered.clear();
    }
}
