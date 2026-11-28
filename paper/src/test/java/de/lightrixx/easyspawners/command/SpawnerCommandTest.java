package de.lightrixx.easyspawners.command;

import de.lightrixx.easyspawners.EasySpawnersPlugin;
import de.lightrixx.easyspawners.core.Messages;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.*;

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
}
