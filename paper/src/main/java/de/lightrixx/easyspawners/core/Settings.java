package de.lightrixx.easyspawners.core;

import de.lightrixx.easyspawners.model.SpawnerType;

import net.kyori.adventure.text.minimessage.MiniMessage;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.plugin.java.JavaPlugin;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public record Settings(
        UUID instanceId,
        MysqlKonfiguration database,
        Set<String> worlds,
        int stackLimit,
        double storageHours,
        double radius,
        int minCycle,
        int maxCycle,
        int checkpointSeconds,
        int chunksPerTick,
        int queueLimit,
        int dropStacks,
        int decimals,
        int managerPercent,
        int retrySeconds,
        Map<String, SpawnerType> types,
        Map<EntityType, String> entityTypes,
        YamlConfiguration messages,
        YamlConfiguration gui,
        YamlConfiguration commands,
        Map<String, List<String>> ranks,
        UpdateKonfiguration update) {
    public boolean enabled(String world) {
        return worlds.isEmpty() || worlds.contains(world);
    }

    public static Settings load(JavaPlugin plugin) throws Exception {
        java.nio.file.Files.createDirectories(plugin.getDataFolder().toPath());
        var templates = new LinkedHashMap<String, String>();
        for (String file :
                new String[] {
                    "general.yml", "spawners.yml", "messages.yml", "gui.yml", "commands.yml"
                }) {
            try (var input =
                    java.util.Objects.requireNonNull(
                            plugin.getResource("config/" + file),
                            "Konfigurationsvorlage fehlt: " + file)) {
                templates.put(
                        file,
                        new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            }
        }
        var prepared =
                KonfigurationsDateien.vorbereiten(plugin.getDataFolder().toPath(), templates);
        YamlConfiguration config = read(prepared, "general.yml");
        UUID instance =
                InstanceIdentity.load(
                        plugin.getDataFolder().toPath(), config.getString("instance-id", ""));
        if (!required(config, "speicher.typ").equalsIgnoreCase("mysql"))
            throw new IllegalArgumentException("EasySpawners verwendet MySQL.");
        var db =
                new MysqlKonfiguration(
                        required(config, "speicher.mysql.host"),
                        integer(config, "speicher.mysql.port", 1, 65535),
                        required(config, "speicher.mysql.datenbank"),
                        required(config, "speicher.mysql.benutzer"),
                        config.getString("speicher.mysql.passwort", ""),
                        config.getBoolean("speicher.mysql.use-ssl"),
                        integer(config, "speicher.mysql.pool-max", 1, 20));
        int stack = integer(config, "general.stack-limit", 1, 4096);
        int min = integer(config, "general.min-cycle-ticks", 20, 72000);
        int max = integer(config, "general.max-cycle-ticks", min, 72000);
        double hours = number(config, "general.storage-hours", 0.01, 168);
        var profiles = new HashMap<String, SpawnerType>();
        var entities = new HashMap<EntityType, String>();
        ConfigurationSection section =
                read(prepared, "spawners.yml").getConfigurationSection("types");
        if (section == null || section.getKeys(false).isEmpty())
            throw new IllegalArgumentException("Lootprofile fehlen.");
        for (String id : section.getKeys(false)) {
            ConfigurationSection profile = section.getConfigurationSection(id);
            if (profile == null) throw new IllegalArgumentException("Ungültiges Profil: " + id);
            EntityType entity = EntityType.valueOf(required(profile, "entity"));
            if (!entity.isAlive() || entities.put(entity, id) != null)
                throw new IllegalArgumentException("Doppelter/ungültiger Mobtyp.");
            ConfigurationSection drops = profile.getConfigurationSection("loot");
            if (drops == null) throw new IllegalArgumentException("Loot fehlt: " + id);
            var loot = new ArrayList<SpawnerType.Loot>();
            for (String name : drops.getKeys(false)) {
                Material material = Material.matchMaterial(name);
                if (material == null
                        || !material.isItem()
                        || material.isAir()
                        || material == Material.SPAWNER) {
                    throw new IllegalArgumentException("Ungültiges Lootmaterial: " + name);
                }
                loot.add(
                        new SpawnerType.Loot(
                                material.name(),
                                new BigDecimal(required(drops, name + ".price")),
                                integer(drops, name + ".weight", 1, 10000)));
            }
            var type =
                    new SpawnerType(
                            id,
                            entity.name(),
                            required(profile, "name"),
                            new BigDecimal(required(profile, "money-per-hour")),
                            loot);
            if (!Double.isFinite(type.itemsPerHour())
                    || type.itemsPerHour() <= 0
                    || type.itemsPerHour() * stack * max / 72000.0 > 16000
                    || type.capacity(stack, hours) > 1_000_000_000L) {
                throw new IllegalArgumentException(
                        "Profil überschreitet Produktions-/Speichergrenzen: " + id);
            }
            profiles.put(id, type);
        }
        var messages = read(prepared, "messages.yml");
        var defaults = new YamlConfiguration();
        try (var reader =
                new java.io.InputStreamReader(
                        java.util.Objects.requireNonNull(plugin.getResource("config/messages.yml")),
                        java.nio.charset.StandardCharsets.UTF_8)) {
            defaults.load(reader);
        }
        for (String message : defaults.getKeys(false)) {
            if (!messages.contains(message))
                throw new IllegalArgumentException("Nachricht fehlt: " + message);
            if (!message.equals("help")) required(messages, message);
        }
        // MiniMessage-Syntax vor der gemeinsamen Übernahme prüfen.
        var mini = MiniMessage.miniMessage();
        for (String message : messages.getKeys(false))
            if (messages.isString(message)) mini.deserialize(messages.getString(message));
        var gui = read(prepared, "gui.yml");
        required(gui, "title");
        Set<Integer> slots = new HashSet<>();
        for (String action :
                new String[] {
                    "previous", "next", "sell", "take", "drop", "close", "overview", "production"
                }) {
            String path = "buttons." + action;
            boolean header = action.equals("overview") || action.equals("production");
            int slot = integer(gui, path + ".slot", header ? 0 : 45, header ? 8 : 53);
            Material material = Material.matchMaterial(required(gui, path + ".material"));
            if (slot == 4
                    || !slots.add(slot)
                    || material == null
                    || !material.isItem()
                    || material.isAir()) {
                throw new IllegalArgumentException(
                        "Ungültiger oder doppelter GUI-Platz: " + action);
            }
            required(gui, path + ".name");
            mini.deserialize(gui.getString(path + ".name"));
        }
        for (String path :
                List.of(
                        "info",
                        "overview.info",
                        "overview.entry",
                        "overview.loading",
                        "overview.empty",
                        "overview.previous",
                        "overview.next",
                        "overview.scope",
                        "overview.refresh",
                        "overview.close")) {
            mini.deserialize(required(gui, path + ".name"));
            validateDescription(gui, path + ".lore", mini);
        }
        for (String path :
                List.of(
                        "loot.owner",
                        "loot.viewer",
                        "sale.owner",
                        "sale.manager",
                        "sale.unavailable")) {
            validateDescription(gui, path, mini);
        }
        for (String path :
                List.of(
                        "overview.title",
                        "overview.owned",
                        "overview.trusted",
                        "production.pause",
                        "production.resume")) {
            mini.deserialize(required(gui, path));
        }
        var commands = read(prepared, "commands.yml");
        for (String action : List.of("root", "version", "reload", "diagnostics", "update")) {
            for (String alias : commands.getStringList("aliases." + action)) {
                if (!alias.matches("[a-z0-9][a-z0-9_-]{0,47}"))
                    throw new IllegalArgumentException("Ungültiger Befehlsalias: " + alias);
            }
        }
        var ranks = new HashMap<String, List<String>>();
        var bundles = config.getConfigurationSection("rang-buendel");
        if (bundles != null)
            for (String group : bundles.getKeys(false)) {
                if (!group.matches("[a-z0-9_-]{1,48}"))
                    throw new IllegalArgumentException("Ungültiges Rang-Bündel: " + group);
                List<String> nodes = bundles.getStringList(group);
                if (nodes.stream().anyMatch(node -> !node.matches("easyspawners\\.[a-z0-9_.*-]+")))
                    throw new IllegalArgumentException("Ungültige Bündel-Permission.");
                ranks.put(group, List.copyOf(nodes));
            }
        var update =
                new UpdateKonfiguration(
                        config.getString("update.github-repository", ""),
                        required(config, "update.channel"),
                        config.getBoolean("update.auto-check-beim-start"),
                        integer(config, "update.intervall-minuten", 0, 10080),
                        config.getBoolean("update.bestaetigung-fuer-apply"));
        Settings result =
                new Settings(
                        instance,
                        db,
                        Set.copyOf(config.getStringList("general.worlds")),
                        stack,
                        hours,
                        number(config, "general.activation-radius", 1, 64),
                        min,
                        max,
                        integer(config, "general.checkpoint-seconds", 1, 60),
                        integer(config, "general.chunks-per-tick", 1, 16),
                        integer(config, "general.io-queue-limit", 16, 65536),
                        integer(config, "general.drop-stacks-per-action", 1, 64),
                        integer(config, "economy.decimal-places", 0, 8),
                        integer(config, "economy.manager-share-percent", 0, 100),
                        integer(config, "economy.retry-seconds", 5, 600),
                        Map.copyOf(profiles),
                        Map.copyOf(entities),
                        messages,
                        gui,
                        commands,
                        Map.copyOf(ranks),
                        update);
        prepared.speichern();
        return result;
    }

    private static YamlConfiguration read(KonfigurationsDateien.Satz prepared, String file)
            throws Exception {
        var yaml = new YamlConfiguration();
        yaml.loadFromString(prepared.inhalte().get(file));
        if (yaml.getKeys(false).isEmpty())
            throw new IllegalArgumentException("Leere Konfiguration: " + file);
        return yaml;
    }

    private static void validateDescription(
            ConfigurationSection gui, String path, MiniMessage mini) {
        if (!gui.isList(path))
            throw new IllegalArgumentException("GUI-Beschreibung fehlt: " + path);
        for (String line : gui.getStringList(path)) mini.deserialize(line);
    }

    private static String required(ConfigurationSection config, String path) {
        Object value = config.get(path);
        if (value == null || value.toString().isBlank())
            throw new IllegalArgumentException("Einstellung fehlt: " + path);
        return value.toString();
    }

    private static int integer(ConfigurationSection config, String path, int min, int max) {
        int value = Integer.parseInt(required(config, path));
        if (value < min || value > max)
            throw new IllegalArgumentException("Wertebereich verletzt: " + path);
        return value;
    }

    private static double number(ConfigurationSection config, String path, double min, double max) {
        double value = Double.parseDouble(required(config, path));
        if (!Double.isFinite(value) || value < min || value > max)
            throw new IllegalArgumentException("Wertebereich verletzt: " + path);
        return value;
    }
}
