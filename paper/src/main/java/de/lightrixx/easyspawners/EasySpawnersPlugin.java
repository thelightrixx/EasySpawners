package de.lightrixx.easyspawners;

import de.lightrixx.easyspawners.command.CommandRegistration;
import de.lightrixx.easyspawners.command.SpawnerCommand;
import de.lightrixx.easyspawners.core.Messages;
import de.lightrixx.easyspawners.core.RangBuendel;
import de.lightrixx.easyspawners.core.Settings;
import de.lightrixx.easyspawners.economy.EconomySystemAdapter;
import de.lightrixx.easyspawners.gui.SpawnerMenus;
import de.lightrixx.easyspawners.service.SpawnerManager;
import de.lightrixx.easyspawners.storage.DateiSicherung;
import de.lightrixx.easyspawners.storage.IoQueue;
import de.lightrixx.easyspawners.storage.MysqlStore;
import de.lightrixx.easyspawners.update.UpdateService;
import de.lightrixx.easyspawners.util.StartBanner;
import de.lightrixx.easyspawners.world.SpawnerItems;
import de.lightrixx.easyspawners.world.WorldListener;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

import java.time.Duration;
import java.util.Objects;

public final class EasySpawnersPlugin extends JavaPlugin {
    private de.lightrixx.easyspawners.command.FamilienBefehle familienBefehle;
    private long updateGeneration;
    private volatile Settings settings;
    private volatile MysqlStore store;
    private IoQueue io;
    private Messages messages;
    private SpawnerItems items;
    private SpawnerMenus menus;
    private WorldListener worldListener;
    private SpawnerManager manager;
    private volatile boolean stopping;
    private CommandRegistration aliases;
    private SpawnerCommand command;
    private UpdateService updates;

    @Override
    public void onEnable() {
        try {
            java.nio.file.Files.createDirectories(getDataFolder().toPath());
            DateiSicherung.bootSnapshot(getDataFolder().toPath());
            DateiSicherung.bootSnapshot(getDataFolder().toPath().resolve("config"));
            settings = Settings.load(this);
            for (String line :
                    StartBanner.zeilen(
                            getPluginMeta().getVersion(),
                            "Paper " + getServer().getMinecraftVersion()))
                getSLF4JLogger().info(line);
            messages = new Messages(() -> settings);
            items = new SpawnerItems(this, () -> settings);
            updates = new UpdateService(getPluginMeta().getVersion(), getPluginMeta().getAPIVersion().startsWith("1.21") ? "paper-1.21" : "paper");
            var economy = new EconomySystemAdapter(getServer());
            io = new IoQueue(settings.queueLimit());
            menus = new SpawnerMenus(this);
            worldListener = new WorldListener(this);
            getServer().getPluginManager().registerEvents(worldListener, this);
            getServer().getPluginManager().registerEvents(menus, this);
            command = new SpawnerCommand(this);
            var root = Objects.requireNonNull(getCommand("easyspawners"));
            root.setExecutor(command);
            root.setTabCompleter(command);
            familienBefehle = de.lightrixx.easyspawners.command.FamilienBefehle.registrieren(this,
                    (sender, key, werte) -> messages.send(sender, key, werte), this::hasPermission);
            aliases = new CommandRegistration(this, familienBefehle);
            if (settings.update().checkOnStart() && !settings.update().repository().isEmpty())
                checkUpdate(null);
            Bukkit.getScheduler()
                    .runTaskTimer(
                            this,
                            () -> {
                                int minutes = settings.update().intervalMinutes();
                                if (minutes > 0
                                        && !settings.update().repository().isEmpty()
                                        && System.currentTimeMillis() - updates.status().checkedAt()
                                                >= minutes * 60000L) checkUpdate(null);
                            },
                            1200,
                            1200);
            io.submit(
                            () -> {
                                store = new MysqlStore(settings.database(), settings.instanceId());
                                store.initialize();
                                return store.recovery();
                            })
                    .whenComplete(
                            (recovery, failure) ->
                                    main(
                                            () -> {
                                                if (failure != null) {
                                                    failure(
                                                            "MySQL-Start fehlgeschlagen; speicher.mysql in config/general.yml prüfen",
                                                            failure);
                                                    getServer()
                                                            .getPluginManager()
                                                            .disablePlugin(this);
                                                    return;
                                                }
                                                manager =
                                                        new SpawnerManager(
                                                                this, io, store, economy, items,
                                                                messages, recovery);
                                                for (var world : getServer().getWorlds())
                                                    for (var chunk : world.getLoadedChunks())
                                                        manager.scan(chunk);
                                                Bukkit.getScheduler()
                                                        .runTaskTimer(
                                                                this, () -> manager.tick(), 1, 1);
                                                Bukkit.getScheduler()
                                                        .runTaskTimer(this, menus::refresh, 40, 40);
                                                getSLF4JLogger()
                                                        .info(
                                                                "EasySpawners {} bereit: {} Profile, MySQL, EconomyApi. {} offene Item-Vorgänge.",
                                                                getPluginMeta().getVersion(),
                                                                settings.types().size(),
                                                                recovery.transfers().size());
                                            }));
        } catch (Exception failure) {
            failure(
                    "EasySpawners konnte nicht starten. Benötigt wird die öffentliche EconomyApi mit Transaktions-IDs.",
                    failure);
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    public void main(Runnable task) {
        if (stopping || !isEnabled()) return;
        if (Bukkit.isPrimaryThread()) task.run();
        else {
            try {
                Bukkit.getScheduler()
                        .runTask(
                                this,
                                () -> {
                                    if (!stopping && isEnabled()) task.run();
                                });
            } catch (org.bukkit.plugin.IllegalPluginAccessException failure) {
                if (!stopping)
                    failure("Serverthread-Rückmeldung konnte nicht zugestellt werden", failure);
            }
        }
    }

    public void reloadSettings(CommandSender sender) {
        if (io == null) {
            messages.send(sender, "not-ready");
            return;
        }
        io.submit(() -> Settings.load(this))
                .whenComplete(
                        (next, failure) ->
                                main(
                                        () -> {
                                            if (failure != null) {
                                                failure("Konfiguration ungültig", failure);
                                                messages.send(sender, "reload-failed");
                                                return;
                                            }
                                            if (!next.instanceId().equals(settings.instanceId())
                                                    || !next.database().equals(settings.database())
                                                    || next.queueLimit() != settings.queueLimit()) {
                                                messages.send(
                                                        sender,
                                                        "usage",
                                                        java.util.Map.of(
                                                                "usage",
                                                                "MySQL, Instanzkennung und I/O-Queue benötigen einen Neustart."));
                                                return;
                                            }
                                            menus.close();
                                            updateGeneration++;
                                            updates.invalidate();
                                            settings = next;
                                            aliases.close();
                                            aliases = new CommandRegistration(this, familienBefehle);
                                            if (manager != null)
                                                for (var world : Bukkit.getWorlds())
                                                    for (var chunk : world.getLoadedChunks())
                                                        manager.scan(chunk);
                                            messages.send(sender, "reload-done");
                                        }));
    }

    public void failure(String message, Throwable failure) {
        getSLF4JLogger().error(message, failure);
    }

    public boolean hasPermission(CommandSender sender, String permission) {
        if (sender.isPermissionSet(permission) && !sender.hasPermission(permission)) return false;
        return RangBuendel.erlaubt(permission, settings.ranks(), sender::hasPermission)
                || (java.util.List.of("easyspawners.reload", "easyspawners.diagnostics", "easyspawners.update").contains(permission)
                    && RangBuendel.erlaubt("easyspawners.admin", settings.ranks(), sender::hasPermission));
    }

    public String version() {
        return getPluginMeta().getVersion();
    }

    public String commonVersion() {
        return de.lightrixx.easyspawners.util.PluginVersion.class
                .getPackage()
                .getImplementationVersion();
    }

    public UpdateService updates() {
        return updates;
    }

    public void checkUpdate(CommandSender sender) {
        long stand = updateGeneration;
        updates.check(settings.update())
                .whenComplete(
                        (status, failure) ->
                                main(
                                        () -> {
                                            if (stand != updateGeneration) return;
                                            if (failure != null) {
                                                failure("Update-Prüfung fehlgeschlagen", failure);
                                                if (sender != null)
                                                    messages.send(
                                                            sender,
                                                            "update-status",
                                                            java.util.Map.of(
                                                                    "status",
                                                                    "Prüfung fehlgeschlagen; siehe Serverlog"));
                                            } else if (sender != null)
                                                messages.send(
                                                        sender,
                                                        "update-status",
                                                        java.util.Map.of("status", status.text()));
                                            else if (status.candidate() != null)
                                                getSLF4JLogger().info("Update: {}", status.text());
                                        }));
    }

    public void stageUpdate(CommandSender sender) {
        long stand = updateGeneration;
        if (getServer().getUpdateFolder() == null || getServer().getUpdateFolder().isBlank()) {
            messages.send(sender, "update-status", java.util.Map.of("status", "Papers Update-Ordner ist deaktiviert. Bitte in bukkit.yml einen eigenen Update-Ordner einrichten."));
            return;
        }
        updates.stage(
                        settings.update(),
                        getServer().getUpdateFolderFile().toPath(),
                        getFile().getName(), getFile().toPath())
                .whenComplete(
                        (status, failure) ->
                                main(
                                        () -> {
                                            if (stand != updateGeneration) return;
                                            if (failure != null) {
                                                failure(
                                                        "Update-Datei wurde nicht vorbereitet",
                                                        failure);
                                                messages.send(
                                                        sender,
                                                        "update-status",
                                                        java.util.Map.of(
                                                                "status",
                                                                "Vorbereitung fehlgeschlagen; siehe Serverlog"));
                                            } else
                                                messages.send(
                                                        sender,
                                                        "update-status",
                                                        java.util.Map.of("status", status.text()));
                                        }));
    }

    public Settings settings() {
        return settings;
    }

    public Messages messages() {
        return messages;
    }

    public SpawnerItems items() {
        return items;
    }

    public SpawnerMenus menus() {
        return menus;
    }

    public WorldListener worldListener() {
        return worldListener;
    }

    public SpawnerManager manager() {
        return manager;
    }

    public boolean ready() {
        return store != null && store.healthy() && manager != null && !stopping;
    }

    @Override
    public void onDisable() {
        stopping = true;
        getServer().getScheduler().cancelTasks(this);
        if (aliases != null) aliases.close();
        if (updates != null) updates.close();
        if (menus != null) menus.close();
        if (manager != null) manager.shutdown();
        if (io == null) return;
        io.submit(
                        () -> {
                            if (store != null) store.close();
                            return null;
                        })
                .exceptionally(
                        failure -> {
                            failure("MySQL konnte nicht sauber geschlossen werden", failure);
                            return null;
                        });
        try {
            if (!io.drain(Duration.ofSeconds(15)))
                getSLF4JLogger()
                        .warn(
                                "MySQL-Aufträge laufen noch aus; offene Übergaben bleiben im Journal.");
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            failure("Warten auf MySQL unterbrochen", failure);
        }
    }
}
