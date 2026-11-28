package de.lightrixx.easyspawners.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

import org.bukkit.command.CommandSender;

import java.util.Map;
import java.util.function.Supplier;

public final class Messages {
    private final Supplier<Settings> settings;
    private final MiniMessage mini = MiniMessage.miniMessage();

    public Messages(Supplier<Settings> settings) {
        this.settings = settings;
    }

    public Component render(String text, Map<String, ?> values) {
        TagResolver.Builder resolver = TagResolver.builder();
        values.forEach(
                (key, value) ->
                        resolver.resolver(Placeholder.unparsed(key, String.valueOf(value))));
        return mini.deserialize(text, resolver.build());
    }

    public void send(CommandSender target, String key) {
        send(target, key, Map.of());
    }

    public void send(CommandSender target, String key, Map<String, ?> values) {
        var file = settings.get().messages();
        target.sendMessage(
                render(
                        file.getString("prefix", "")
                                + file.getString(key, "<red>Nachricht fehlt: " + key),
                        values));
    }
}
