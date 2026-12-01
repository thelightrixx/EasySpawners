package de.lightrixx.easyspawners.command;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.Mockito.*;

import de.lightrixx.easyspawners.EasySpawnersPlugin;
import de.lightrixx.easyspawners.core.Settings;

import org.bukkit.Server;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.PluginCommandYamlParser;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginDescriptionFile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

class CommandRegistrationTest {
    private final EasySpawnersPlugin plugin = mock(EasySpawnersPlugin.class);
    private final CommandMap commandMap = mock(CommandMap.class);
    private final Map<String, Command> known = new HashMap<>();
    private final YamlConfiguration aliases = new YamlConfiguration();
    private final Logger log = mock(Logger.class);
    private PluginCommand root;

    @BeforeEach
    void setup() throws Exception {
        try (var input = getClass().getResourceAsStream("/plugin.yml")) {
            when(plugin.getDescription()).thenReturn(new PluginDescriptionFile(input));
        }
        when(plugin.isEnabled()).thenReturn(true);
        root = (PluginCommand) PluginCommandYamlParser.parse(plugin).getFirst();
        when(plugin.getCommand("easyspawners")).thenReturn(root);
        var server = mock(Server.class);
        when(plugin.getServer()).thenReturn(server);
        when(server.getCommandMap()).thenReturn(commandMap);
        when(plugin.getSLF4JLogger()).thenReturn(log);
        var settings = mock(Settings.class);
        when(plugin.settings()).thenReturn(settings);
        when(settings.commands()).thenReturn(aliases);
        known.put("easyspawners", root);
        for (String alias : root.getAliases()) known.put(alias, root);
        when(commandMap.getCommand(anyString())).thenAnswer(call -> known.get(call.getArgument(0)));
        when(commandMap.getKnownCommands()).thenReturn(known);
        when(commandMap.register(eq("easyspawners"), any(Command.class)))
                .thenAnswer(
                        call -> {
                            Command command = call.getArgument(1);
                            command.register(commandMap);
                            known.put(command.getName(), command);
                            known.put("easyspawners:" + command.getName(), command);
                            return true;
                        });
    }

    @Test
    void fixedAliasesForwardEverySubcommandAndTabCompletionWithAnEmptyConfiguration() {
        assertEquals(List.of("es", "spawners", "spawner"), root.getAliases());
        var player = mock(Player.class);
        when(player.hasPermission(anyString())).thenReturn(true);
        var backend = mock(TabExecutor.class);
        when(backend.onCommand(any(), any(), anyString(), any())).thenReturn(true);
        var family = FamilienBefehle.verbinden(backend, backend, (sender, key, values) -> {});
        root.setExecutor(family);
        root.setTabCompleter(family);
        try (var registration = new CommandRegistration(plugin, family)) {
            for (String alias : root.getAliases()) {
                for (var entry : BefehlsKatalog.EINTRAEGE) {
                    if (entry.name().equals("help")) continue;
                    var arguments = new ArrayList<String>();
                    arguments.add(entry.name());
                    for (int i = 0; i < entry.minimum(); i++) arguments.add("Argument" + i);
                    assertTrue(root.execute(player, alias, arguments.toArray(String[]::new)));
                    var routed = new ArrayList<>(entry.route());
                    routed.addAll(arguments.subList(1, arguments.size()));
                    verify(backend)
                            .onCommand(
                                    eq(player),
                                    eq(root),
                                    eq(alias),
                                    aryEq(routed.toArray(String[]::new)));
                }
                assertEquals(
                        BefehlsKatalog.EINTRAEGE.stream()
                                .map(FamilienBefehle.Eintrag::name)
                                .sorted()
                                .toList(),
                        root.tabComplete(player, alias, new String[] {""}));
                assertEquals(
                        List.of("1", "2"),
                        root.tabComplete(player, alias, new String[] {"help", ""}));
            }
        }
        for (String alias : root.getAliases()) assertSame(root, known.get(alias));
    }

    @Test
    void legacyAliasListsAndReloadKeepTheFixedAliasesWithoutCollisionWarnings() {
        aliases.set("aliases.root", List.of("espawners", "es", "spawners", "spawner"));
        var executor = mock(TabExecutor.class);
        for (int reload = 0; reload < 2; reload++) {
            try (var registration = new CommandRegistration(plugin, executor)) {
                assertNotSame(root, known.get("espawners"));
                for (String alias : root.getAliases()) assertSame(root, known.get(alias));
                verifyNoInteractions(log);
            }
            assertNull(known.get("espawners"));
            assertNull(known.get("easyspawners:espawners"));
            for (String alias : root.getAliases()) assertSame(root, known.get(alias));
        }
    }

    @Test
    void foreignCommandsArePreservedAndReported() {
        var foreign = mock(Command.class);
        known.put("belegt", foreign);
        aliases.set("aliases.root", List.of("belegt"));
        try (var registration = new CommandRegistration(plugin, mock(TabExecutor.class))) {
            assertSame(foreign, known.get("belegt"));
        }
        assertSame(foreign, known.get("belegt"));
        verify(commandMap, never()).register(anyString(), any(Command.class));
        verify(log).warn("Befehlsalias {} ist bereits belegt und wird nicht übernommen.", "belegt");
    }
}
