package de.lightrixx.easyspawners.command;

import static org.mockito.Mockito.*;

import de.lightrixx.easyspawners.EasySpawnersPlugin;
import de.lightrixx.easyspawners.core.Messages;
import de.lightrixx.easyspawners.gui.SpawnerMenus;
import de.lightrixx.easyspawners.model.SpawnerDirectory;
import de.lightrixx.easyspawners.service.SpawnerManager;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SpawnerCommandTest {
    private final EasySpawnersPlugin plugin = mock(EasySpawnersPlugin.class);
    private final CommandSender sender = mock(CommandSender.class);
    private final Command command = mock(Command.class);
    private final SpawnerCommand backend = new SpawnerCommand(plugin);

    @BeforeEach void vorbereiten() {
        when(plugin.messages()).thenReturn(mock(Messages.class));
    }

    private void ausfuehren(String... args) { backend.onCommand(sender, command, "easyspawners", args); }

    @Test void updateBrauchtSeinEinzelrechtUndEineExakteBestaetigung() {
        ausfuehren("update", "check");
        verify(plugin, never()).checkUpdate(any());
        when(plugin.hasPermission(sender, "easyspawners.update")).thenReturn(true);
        ausfuehren("update", "CHECK");
        verify(plugin).checkUpdate(sender);
        ausfuehren("update", "check", "zu-viel");
        verify(plugin, times(1)).checkUpdate(sender);
        ausfuehren("update", "apply");
        ausfuehren("update", "apply", "falsch");
        ausfuehren("update", "apply", "confirm", "zu-viel");
        verify(plugin, never()).stageUpdate(any());
        ausfuehren("update", "APPLY", "CONFIRM");
        verify(plugin).stageUpdate(sender);
    }

    @Test void reloadMitEinzelrechtVerwirftUeberzaehligeArgumente() {
        when(plugin.hasPermission(sender, "easyspawners.reload")).thenReturn(true);
        ausfuehren("reload", "zu-viel");
        verify(plugin, never()).reloadSettings(any());
        ausfuehren("reload");
        verify(plugin).reloadSettings(sender);
    }

    @Test
    void menueBehaeltMehrteiligeSucheUndBegrenztDenSuchtext() {
        var player = mock(Player.class);
        var menus = mock(SpawnerMenus.class);
        when(plugin.hasPermission(player, "easyspawners.use")).thenReturn(true);
        when(plugin.manager()).thenReturn(mock(SpawnerManager.class));
        when(plugin.menus()).thenReturn(menus);
        backend.onCommand(player, command, "easyspawners", new String[] {"menu", "Farm", "Nord"});
        verify(menus).openDirectory(player, SpawnerDirectory.Scope.OWNED, "Farm Nord", 1);
        backend.onCommand(player, command, "easyspawners", new String[] {"menu", "A".repeat(49)});
        verify(menus, times(1)).openDirectory(any(), any(), anyString(), anyInt());
        verify(plugin.messages()).send(player, "invalid-search");
    }

    @Test
    void produktionsBefehlVerwirftUngueltigeOperationenVorDerWeltabfrage() {
        var player = mock(Player.class);
        when(plugin.hasPermission(eq(player), anyString())).thenReturn(true);
        when(plugin.manager()).thenReturn(mock(SpawnerManager.class));
        backend.onCommand(player, command, "easyspawners", new String[] {"production", "toggle"});
        backend.onCommand(
                player, command, "easyspawners", new String[] {"production", "pause", "zu-viel"});
        verify(player, never()).getTargetBlockExact(anyInt());
    }
}
