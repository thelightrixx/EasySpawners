package de.lightrixx.easyspawners.service;

import de.lightrixx.easyspawners.EasySpawnersPlugin;
import de.lightrixx.easyspawners.core.Messages;
import de.lightrixx.easyspawners.core.Settings;
import de.lightrixx.easyspawners.economy.EconomyGateway;
import de.lightrixx.easyspawners.model.BlockPosition;
import de.lightrixx.easyspawners.model.Sale;
import de.lightrixx.easyspawners.model.SpawnerDirectory;
import de.lightrixx.easyspawners.model.SpawnerState;
import de.lightrixx.easyspawners.model.Transfer;
import de.lightrixx.easyspawners.storage.IoQueue;
import de.lightrixx.easyspawners.storage.MysqlStore;
import de.lightrixx.easyspawners.world.SpawnerItems;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.random.RandomGenerator;

public final class SpawnerManager {
    public enum ProductionStatus {
        ACTIVE,
        NO_PLAYER,
        PAUSED,
        FULL,
        WILD,
        UNLOADED,
        DISABLED,
        BUSY,
        LOCKED,
        UNAVAILABLE,
        MISSING,
        UNKNOWN_TYPE
    }

    public static final class Entry {
        public SpawnerState state, persisted;
        public boolean busy, failed, loaded = true;

        Entry(SpawnerState state, SpawnerState persisted) {
            this.state = state;
            this.persisted = persisted;
        }
    }

    public record ChunkKey(UUID world, int x, int z) {}

    private final EasySpawnersPlugin plugin;
    private final IoQueue io;
    private final MysqlStore store;
    private final EconomyGateway economy;
    private final SpawnerItems items;
    private final Messages messages;
    private final Map<UUID, Entry> entries = new HashMap<>();
    private final Map<BlockPosition, Entry> positions = new HashMap<>();
    private final Map<ChunkKey, Set<UUID>> chunks = new HashMap<>();
    private final ArrayDeque<ChunkKey> scans = new ArrayDeque<>();
    private final Set<ChunkKey> queued = new HashSet<>();
    private final Map<UUID, Transfer> transfers = new LinkedHashMap<>();
    private final Map<UUID, UUID> sales = new LinkedHashMap<>();
    private final Set<UUID> ownerQueries = new HashSet<>();
    private final Set<UUID> directoryQueries = new HashSet<>();
    private Set<UUID> nearby = Set.of();
    private final SaleProcessor processor;
    private final RandomGenerator random = RandomGenerator.getDefault();
    private int tick, active, scanRunning, retryCursor;
    private boolean heartbeatRunning;

    public SpawnerManager(
            EasySpawnersPlugin plugin,
            IoQueue io,
            MysqlStore store,
            EconomyGateway economy,
            SpawnerItems items,
            Messages messages,
            MysqlStore.Recovery recovery) {
        this.plugin = plugin;
        this.io = io;
        this.store = store;
        this.economy = economy;
        this.items = items;
        this.messages = messages;
        for (Transfer transfer : recovery.transfers()) transfers.put(transfer.id(), transfer);
        for (Sale sale : recovery.sales()) sales.put(sale.id(), sale.spawnerId());
        processor =
                new SaleProcessor(
                        io,
                        store,
                        economy,
                        (outcome, failure) -> plugin.main(() -> saleCompleted(outcome, failure)));
    }

    public Settings settings() {
        return plugin.settings();
    }

    public Entry at(Block block) {
        return positions.get(position(block));
    }

    public Entry entry(UUID id) {
        return entries.get(id);
    }

    public static BlockPosition position(Block block) {
        return new BlockPosition(
                block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
    }

    public static ChunkKey key(BlockPosition position) {
        return new ChunkKey(position.world(), position.chunkX(), position.chunkZ());
    }

    public void scan(Chunk chunk) {
        if (!settings().enabled(chunk.getWorld().getName())) return;
        var key = new ChunkKey(chunk.getWorld().getUID(), chunk.getX(), chunk.getZ());
        if (queued.add(key)) scans.add(key);
    }

    public void placed(SpawnerState state) {
        Entry entry = new Entry(state, null);
        put(entry);
        persist(List.of(entry));
    }

    private void put(Entry entry) {
        entries.put(entry.state.id(), entry);
        positions.put(entry.state.position(), entry);
        chunks.computeIfAbsent(key(entry.state.position()), unused -> new HashSet<>())
                .add(entry.state.id());
    }

    private void remove(Entry entry) {
        entries.remove(entry.state.id(), entry);
        positions.remove(entry.state.position(), entry);
        var set = chunks.get(key(entry.state.position()));
        if (set != null) {
            set.remove(entry.state.id());
            if (set.isEmpty()) chunks.remove(key(entry.state.position()));
        }
    }

    public void unload(Chunk chunk) {
        var key = new ChunkKey(chunk.getWorld().getUID(), chunk.getX(), chunk.getZ());
        Set<UUID> ids = chunks.remove(key);
        if (ids == null) return;
        var save = new ArrayList<Entry>();
        for (UUID id : ids) {
            Entry entry = entries.get(id);
            if (entry == null) continue;
            entry.loaded = false;
            positions.remove(entry.state.position(), entry);
            if (!entry.busy && !entry.failed) {
                if (entry.state != entry.persisted) save.add(entry);
                else entries.remove(id, entry);
            }
        }
        persist(save);
    }

    public void tick() {
        tick++;
        if (store.healthy()) {
            for (int n = 0;
                    n < settings().chunksPerTick() && scanRunning < 4 && !scans.isEmpty();
                    n++) {
                ChunkKey key = scans.remove();
                scanRunning++;
                io.submit(() -> store.loadChunk(key.world(), key.x(), key.z()))
                        .whenComplete(
                                (states, failure) ->
                                        plugin.main(
                                                () -> {
                                                    scanRunning--;
                                                    queued.remove(key);
                                                    if (failure != null) {
                                                        store.unavailable();
                                                        if (queued.add(key)) scans.add(key);
                                                        plugin.failure(
                                                                "Chunk konnte nicht geladen werden",
                                                                failure);
                                                        return;
                                                    }
                                                    var world = Bukkit.getWorld(key.world());
                                                    if (world != null
                                                            && world.isChunkLoaded(
                                                                    key.x(), key.z()))
                                                        reconcile(
                                                                world.getChunkAt(key.x(), key.z()),
                                                                states);
                                                }));
            }
        }
        if (tick % 20 == 0) produce();
        if (tick % (20 * settings().checkpointSeconds()) == 0 && store.healthy()) {
            var dirty =
                    entries.values().stream()
                            .filter(e -> !e.busy && !e.failed && e.state != e.persisted)
                            .toList();
            for (int i = 0; i < dirty.size(); i += 256)
                persist(dirty.subList(i, Math.min(i + 256, dirty.size())));
        }
        if (tick % 200 == 0 && !heartbeatRunning) {
            heartbeatRunning = true;
            io.submit(
                            () -> {
                                store.heartbeat();
                                return null;
                            })
                    .whenComplete(
                            (unused, failure) ->
                                    plugin.main(
                                            () -> {
                                                heartbeatRunning = false;
                                                if (failure != null)
                                                    plugin.failure(
                                                            "MySQL-Verbindung/Instanz-Lease nicht verfügbar",
                                                            failure);
                                                else recoverFailed();
                                            }));
        }
        if (tick % (20 * settings().retrySeconds()) == 0 && store.healthy() && !sales.isEmpty()) {
            List<UUID> ids = List.copyOf(sales.keySet());
            for (int n = 0; n < Math.min(4, ids.size()); n++)
                processor.start(ids.get(Math.floorMod(retryCursor++, ids.size())));
        }
    }

    private void reconcile(Chunk chunk, List<SpawnerState> saved) {
        Map<UUID, SpawnerState> byId = new HashMap<>();
        Map<BlockPosition, SpawnerState> byPosition = new HashMap<>();
        for (SpawnerState state : saved) {
            byId.put(state.id(), state);
            byPosition.put(state.position(), state);
        }
        for (var blockState : chunk.getTileEntities()) {
            if (!(blockState instanceof CreatureSpawner spawner)) continue;
            try {
                SpawnerState state;
                if (items.marked(spawner)) {
                    UUID id = items.id(spawner);
                    state = byId.get(id);
                    if (state == null) {
                        if (items.registered(spawner)) {
                            spawner.setSpawnCount(0);
                            spawner.update(true, false);
                            plugin.getSLF4JLogger()
                                    .error(
                                            "Registrierter Spawner {} fehlt in MySQL; keine automatische Neuerstellung.",
                                            id);
                            continue;
                        }
                        state = items.recoverRegistration(spawner);
                    }
                } else {
                    state = byPosition.get(position(spawner.getBlock()));
                    if (state == null) {
                        String type = settings().entityTypes().get(spawner.getSpawnedType());
                        if (type == null) continue;
                        state =
                                new SpawnerState(
                                        UUID.randomUUID(),
                                        position(spawner.getBlock()),
                                        type,
                                        1,
                                        null,
                                        "",
                                        Set.of(),
                                        Map.of(),
                                        0,
                                        settings().minCycle(),
                                        0);
                    }
                }
                if (!state.position().equals(position(spawner.getBlock())))
                    throw new IllegalArgumentException("Spawner-ID steht an falscher Position.");
                Entry existing = entries.get(state.id());
                if (existing != null) {
                    existing.loaded = true;
                    put(existing);
                    continue;
                }
                boolean known =
                        byId.containsKey(state.id()) || byPosition.containsKey(state.position());
                items.write(spawner, state, known);
                Entry entry = new Entry(state, known ? state : null);
                put(entry);
                if (!known) persist(List.of(entry));
            } catch (RuntimeException failure) {
                plugin.failure("Spawner-Metadaten ungültig bei " + spawner.getLocation(), failure);
            }
        }
    }

    private void produce() {
        active = 0;
        nearby = Set.of();
        if (!store.healthy()) return;
        Set<UUID> eligible = new HashSet<>();
        double radius = settings().radius(), radiusSquared = radius * radius;
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getGameMode() == GameMode.SPECTATOR
                    || !settings().enabled(player.getWorld().getName())) continue;
            var loc = player.getLocation();
            int minX = (int) Math.floor(loc.getX() - radius) >> 4,
                    maxX = (int) Math.floor(loc.getX() + radius) >> 4;
            int minZ = (int) Math.floor(loc.getZ() - radius) >> 4,
                    maxZ = (int) Math.floor(loc.getZ() + radius) >> 4;
            for (int x = minX; x <= maxX; x++)
                for (int z = minZ; z <= maxZ; z++) {
                    Set<UUID> ids = chunks.get(new ChunkKey(player.getWorld().getUID(), x, z));
                    if (ids == null) continue;
                    for (UUID id : ids) {
                        Entry entry = entries.get(id);
                        if (entry != null
                                && entry.state
                                                .position()
                                                .distanceSquared(loc.getX(), loc.getY(), loc.getZ())
                                        <= radiusSquared) eligible.add(id);
                    }
                }
        }
        nearby = Set.copyOf(eligible);
        for (UUID id : eligible) {
            Entry entry = entries.get(id);
            if (entry == null
                    || entry.busy
                    || entry.failed
                    || locked(id)
                    || entry.state.owner() == null
                    || entry.state.paused()) continue;
            var type = settings().types().get(entry.state.type());
            if (type == null
                    || entry.state.total()
                            >= type.capacity(entry.state.count(), settings().storageHours())
                    || block(entry.state) == null) continue;
            entry.state =
                    Production.advance(
                            entry.state,
                            type,
                            20,
                            settings().minCycle(),
                            settings().maxCycle(),
                            settings().storageHours(),
                            random);
            active++;
        }
    }

    private void persist(List<Entry> selected) {
        if (selected.isEmpty()) return;
        List<MysqlStore.Change> changes =
                selected.stream().map(e -> new MysqlStore.Change(e.persisted, e.state)).toList();
        selected.forEach(e -> e.busy = true);
        io.submit(
                        () -> {
                            store.save(changes);
                            return null;
                        })
                .whenComplete(
                        (unused, failure) ->
                                plugin.main(
                                        () -> {
                                            for (int i = 0; i < selected.size(); i++) {
                                                Entry entry = selected.get(i);
                                                entry.busy = false;
                                                if (failure != null) entry.failed = true;
                                                else {
                                                    entry.persisted = changes.get(i).after();
                                                    write(entry);
                                                    if (!entry.loaded) remove(entry);
                                                }
                                            }
                                            if (failure != null)
                                                plugin.failure(
                                                        "Spawner-Checkpoint fehlgeschlagen",
                                                        failure);
                                        }));
    }

    private void recoverFailed() {
        var failed = entries.values().stream().filter(e -> e.failed && !e.busy).limit(32).toList();
        if (failed.isEmpty()) return;
        failed.forEach(e -> e.busy = true);
        io.submit(
                        () -> {
                            var result = new HashMap<UUID, SpawnerState>();
                            for (Entry entry : failed)
                                result.put(entry.state.id(), store.load(entry.state.id()));
                            return new Object[] {result, store.recovery()};
                        })
                .whenComplete(
                        (data, failure) ->
                                plugin.main(
                                        () -> {
                                            failed.forEach(e -> e.busy = false);
                                            if (failure != null) {
                                                plugin.failure(
                                                        "Wiederherstellung fehlgeschlagen",
                                                        failure);
                                                return;
                                            }
                                            @SuppressWarnings("unchecked")
                                            var states = (Map<UUID, SpawnerState>) data[0];
                                            var recovery = (MysqlStore.Recovery) data[1];
                                            transfers.clear();
                                            sales.clear();
                                            for (Transfer transfer : recovery.transfers())
                                                transfers.put(transfer.id(), transfer);
                                            for (Sale sale : recovery.sales())
                                                sales.put(sale.id(), sale.spawnerId());
                                            for (Entry entry : failed) {
                                                var state = states.get(entry.state.id());
                                                if (state != null) {
                                                    entry.state = state;
                                                    entry.persisted = state;
                                                    entry.failed = false;
                                                    write(entry);
                                                } else if (entry.persisted == null
                                                        && !locked(entry.state.id())) {
                                                    entry.failed = false;
                                                    persist(List.of(entry));
                                                }
                                            }
                                        }));
    }

    public CreatureSpawner block(SpawnerState state) {
        var p = state.position();
        var world = Bukkit.getWorld(p.world());
        if (world == null || !world.isChunkLoaded(p.chunkX(), p.chunkZ())) return null;
        var block = world.getBlockAt(p.x(), p.y(), p.z()).getState();
        if (block instanceof CreatureSpawner spawner && state.id().equals(items.id(spawner)))
            return spawner;
        return null;
    }

    public void write(Entry entry) {
        var block = block(entry.state);
        if (block != null) items.write(block, entry.state, true);
    }

    public boolean locked(UUID id) {
        return sales.containsValue(id)
                || transfers.values().stream().anyMatch(t -> t.spawnerId().equals(id));
    }

    public boolean allowed(Player player, Entry entry, boolean ownerOnly) {
        if (!plugin.hasPermission(player, "easyspawners.use")) {
            messages.send(player, "no-permission");
            return false;
        }
        if (!settings().enabled(player.getWorld().getName())) {
            messages.send(player, "world-disabled");
            return false;
        }
        if (!store.healthy()) {
            messages.send(player, "not-ready");
            return false;
        }
        if (entry == null || !entry.loaded || block(entry.state) == null) {
            messages.send(player, "look-at-spawner");
            return false;
        }
        if (entry.busy) {
            messages.send(player, "busy");
            return false;
        }
        if (entry.failed || locked(entry.state.id())) {
            messages.send(player, "recovery-lock");
            return false;
        }
        if (!player.getWorld().getUID().equals(entry.state.position().world())
                || entry.state
                                .position()
                                .distanceSquared(player.getX(), player.getY(), player.getZ())
                        > 64) return false;
        boolean permitted =
                ownerOnly
                        ? entry.state.isOwner(player.getUniqueId())
                        : entry.state.canManage(player.getUniqueId());
        if (!permitted) {
            messages.send(player, ownerOnly ? "owner-only" : "access-denied");
            return false;
        }
        return true;
    }

    public void sell(Player player, Entry entry) {
        if (!allowed(player, entry, false)) return;
        var state = entry.state;
        if (state.owner() == null) {
            messages.send(player, "wild");
            return;
        }
        if (state.stock().isEmpty()) {
            messages.send(player, "empty");
            return;
        }
        Sale sale;
        try {
            sale =
                    SalePlanner.plan(
                            state,
                            settings().types().get(state.type()),
                            player.getUniqueId(),
                            player.getName(),
                            settings().managerPercent(),
                            settings().decimals());
        } catch (RuntimeException failure) {
            plugin.failure("Verkauf konnte nicht geplant werden", failure);
            messages.send(player, "failed");
            return;
        }
        entry.busy = true;
        io.submit(
                        () -> {
                            store.beginSale(entry.persisted, state, sale);
                            return null;
                        })
                .whenComplete(
                        (unused, failure) ->
                                plugin.main(
                                        () -> {
                                            entry.busy = false;
                                            if (failure != null) {
                                                entry.failed = true;
                                                plugin.failure(
                                                        "Verkauf konnte nicht reserviert werden",
                                                        failure);
                                                messages.send(player, "failed");
                                                return;
                                            }
                                            entry.state = state.withStock(Map.of());
                                            entry.persisted = entry.state;
                                            sales.put(sale.id(), state.id());
                                            messages.send(player, "sale-pending");
                                            processor.start(sale.id());
                                        }));
    }

    private void saleCompleted(SaleProcessor.Outcome outcome, Throwable failure) {
        if (failure != null) {
            plugin.failure("Auszahlung bleibt für Wiederholung gespeichert", failure);
            return;
        }
        if (outcome.status() == SaleProcessor.Status.PENDING) return;
        Sale sale = outcome.sale();
        sales.remove(sale.id());
        Entry entry = entries.get(sale.spawnerId());
        if (entry != null) {
            entry.busy = true;
            io.submit(() -> store.load(sale.spawnerId()))
                    .whenComplete(
                            (state, loadFailure) ->
                                    plugin.main(
                                            () -> {
                                                entry.busy = false;
                                                if (loadFailure != null || state == null) {
                                                    entry.failed = true;
                                                    plugin.failure(
                                                            "Verkaufsbestand konnte nicht geladen werden",
                                                            loadFailure);
                                                } else {
                                                    entry.state = state;
                                                    entry.persisted = state;
                                                }
                                            }));
        }
        Player actor = Bukkit.getPlayer(sale.actor());
        if (actor != null) {
            if (outcome.status() == SaleProcessor.Status.RESTORED)
                messages.send(actor, "sale-restored");
            else {
                BigDecimal share =
                        sale.payments().stream()
                                .filter(p -> p.recipient().equals(sale.actor()))
                                .map(Sale.Payment::amount)
                                .reduce(BigDecimal.ZERO, BigDecimal::add);
                messages.send(
                        actor,
                        "sale-done",
                        Map.of(
                                "amount",
                                economy.format(sale.total()),
                                "share",
                                economy.format(share)));
            }
        }
    }

    public void mutate(
            Player player,
            Entry entry,
            SpawnerState next,
            String operation,
            String description,
            BooleanSupplier deliver,
            Runnable success) {
        SpawnerState before = entry.state;
        Transfer transfer =
                new Transfer(
                        UUID.randomUUID(),
                        player.getUniqueId(),
                        operation,
                        before,
                        next,
                        description,
                        System.currentTimeMillis());
        entry.busy = true;
        io.submit(
                        () -> {
                            store.transfer(entry.persisted, transfer);
                            return null;
                        })
                .whenComplete(
                        (unused, failure) ->
                                plugin.main(
                                        () -> {
                                            if (failure != null) {
                                                entry.busy = false;
                                                entry.failed = true;
                                                plugin.failure(
                                                        "Item-/Weltvorgang konnte nicht gespeichert werden",
                                                        failure);
                                                messages.send(player, "failed");
                                                return;
                                            }
                                            transfers.put(transfer.id(), transfer);
                                            boolean delivered = false;
                                            try {
                                                delivered =
                                                        store.healthy()
                                                                && player.isOnline()
                                                                && block(before) != null
                                                                && before.position()
                                                                        .world()
                                                                        .equals(
                                                                                player.getWorld()
                                                                                        .getUID())
                                                                && before.position()
                                                                                .distanceSquared(
                                                                                        player
                                                                                                .getX(),
                                                                                        player
                                                                                                .getY(),
                                                                                        player
                                                                                                .getZ())
                                                                        <= 64
                                                                && deliver.getAsBoolean();
                                            } catch (RuntimeException error) {
                                                // Eine teilweise ausgeführte Übergabe ist unklar:
                                                // niemals automatisch wiederholen/zurückrollen.
                                                entry.busy = false;
                                                entry.failed = true;
                                                plugin.failure(
                                                        "Itemausgabe unklar; Vorgang "
                                                                + transfer.id()
                                                                + " manuell prüfen",
                                                        error);
                                                return;
                                            }
                                            boolean accepted = delivered;
                                            io.submit(() -> store.resolve(transfer, accepted))
                                                    .whenComplete(
                                                            (state, resolveFailure) ->
                                                                    plugin.main(
                                                                            () -> {
                                                                                entry.busy = false;
                                                                                if (resolveFailure
                                                                                        != null) {
                                                                                    entry.failed =
                                                                                            true;
                                                                                    plugin.failure(
                                                                                            "Übergabe-Bestätigung fehlt: "
                                                                                                    + transfer
                                                                                                            .id(),
                                                                                            resolveFailure);
                                                                                    return;
                                                                                }
                                                                                transfers.remove(
                                                                                        transfer
                                                                                                .id());
                                                                                if (state == null)
                                                                                    remove(entry);
                                                                                else {
                                                                                    entry.state =
                                                                                            state;
                                                                                    entry.persisted =
                                                                                            state;
                                                                                    write(entry);
                                                                                    if (!entry.loaded)
                                                                                        remove(
                                                                                                entry);
                                                                                }
                                                                                if (accepted)
                                                                                    success.run();
                                                                                else
                                                                                    messages.send(
                                                                                            player,
                                                                                            "failed");
                                                                            }));
                                        }));
    }

    public void trust(Player player, Entry entry, UUID target, boolean add) {
        if (!allowed(player, entry, true)) return;
        var trusted = new HashSet<>(entry.state.trusted());
        if (add) trusted.add(target);
        else trusted.remove(target);
        SpawnerState next =
                entry.state.change(
                        entry.state.count(),
                        trusted,
                        entry.state.stock(),
                        entry.state.credit(),
                        entry.state.remainingTicks());
        entry.busy = true;
        io.submit(
                        () -> {
                            store.save(List.of(new MysqlStore.Change(entry.persisted, next)));
                            return null;
                        })
                .whenComplete(
                        (unused, failure) ->
                                plugin.main(
                                        () -> {
                                            entry.busy = false;
                                            if (failure != null) {
                                                entry.failed = true;
                                                plugin.failure(
                                                        "Freigabe konnte nicht gespeichert werden",
                                                        failure);
                                                messages.send(player, "failed");
                                            } else {
                                                entry.state = next;
                                                entry.persisted = next;
                                                messages.send(player, "trust-done");
                                            }
                                        }));
    }

    public String value(Entry entry) {
        return value(entry.state);
    }

    public String value(SpawnerState state) {
        try {
            return economy.format(settings().types().get(state.type()).value(state.stock()));
        } catch (RuntimeException failure) {
            return "Preis fehlt";
        }
    }

    public record SalePreview(String seller, String owner) {}

    public Optional<SalePreview> salePreview(SpawnerState state, UUID viewer) {
        var type = settings().types().get(state.type());
        if (type == null
                || state.owner() == null
                || state.stock().isEmpty()
                || !state.canManage(viewer)) return Optional.empty();
        SalePlanner.Quote quote;
        try {
            quote =
                    SalePlanner.quote(
                            state,
                            type,
                            viewer,
                            settings().managerPercent(),
                            settings().decimals());
        } catch (IllegalArgumentException unavailable) {
            // Für Altbestände ohne Preis und auf null gerundete Beträge gibt es kein Angebot.
            return Optional.empty();
        }
        String owner = economy.format(quote.ownerAmount());
        String seller = state.isOwner(viewer) ? owner : economy.format(quote.commission());
        return Optional.of(new SalePreview(seller, owner));
    }

    public long capacity(SpawnerState state) {
        var type = settings().types().get(state.type());
        return type == null ? 0 : type.capacity(state.count(), settings().storageHours());
    }

    public String hourlyValue(SpawnerState state) {
        var type = settings().types().get(state.type());
        return type == null
                ? "–"
                : economy.format(type.moneyPerHour().multiply(BigDecimal.valueOf(state.count())));
    }

    public ProductionStatus productionStatus(SpawnerState state) {
        if (state.owner() == null) return ProductionStatus.WILD;
        if (!store.healthy()) return ProductionStatus.UNAVAILABLE;
        Entry entry = entries.get(state.id());
        if (locked(state.id()) || entry != null && entry.failed) return ProductionStatus.LOCKED;
        if (entry != null && entry.busy) return ProductionStatus.BUSY;
        var world = Bukkit.getWorld(state.position().world());
        if (world != null && !settings().enabled(world.getName())) return ProductionStatus.DISABLED;
        if (state.paused()) return ProductionStatus.PAUSED;
        if (world == null || entry == null || !entry.loaded) return ProductionStatus.UNLOADED;
        if (!settings().types().containsKey(state.type())) return ProductionStatus.UNKNOWN_TYPE;
        if (state.total() >= capacity(state)) return ProductionStatus.FULL;
        if (block(state) == null) return ProductionStatus.MISSING;
        return nearby.contains(state.id()) ? ProductionStatus.ACTIVE : ProductionStatus.NO_PLAYER;
    }

    public String productionText(SpawnerState state) {
        return settings()
                .messages()
                .getString(
                        "production-"
                                + productionStatus(state)
                                        .name()
                                        .toLowerCase(java.util.Locale.ROOT));
    }

    public void configure(Player player, Entry entry, String name, boolean paused) {
        if (!plugin.hasPermission(player, "easyspawners.configure")) {
            messages.send(player, "no-permission");
            return;
        }
        if (!allowed(player, entry, true)) return;
        var block = block(entry.state);
        if (block == null || !plugin.worldListener().canInteract(player, block.getBlock())) return;
        if (entry.state.label().equals(name) && entry.state.paused() == paused) {
            messages.send(player, "settings-unchanged");
            return;
        }
        SpawnerState next = entry.state.configure(name, paused), persisted = entry.persisted;
        entry.busy = true;
        io.submit(
                        () -> {
                            store.save(List.of(new MysqlStore.Change(persisted, next)));
                            return null;
                        })
                .whenComplete(
                        (unused, failure) ->
                                plugin.main(
                                        () -> {
                                            entry.busy = false;
                                            if (failure != null) {
                                                entry.failed = true;
                                                plugin.failure(
                                                        "Spawner-Einstellungen konnten nicht gespeichert werden: "
                                                                + next.id(),
                                                        failure);
                                                messages.send(player, "failed");
                                                return;
                                            }
                                            entry.state = next;
                                            entry.persisted = next;
                                            if (!entry.loaded) remove(entry);
                                            messages.send(
                                                    player,
                                                    "settings-saved",
                                                    Map.of(
                                                            "name",
                                                            next.label().isEmpty()
                                                                    ? next.type()
                                                                    : next.label(),
                                                            "state",
                                                            next.paused()
                                                                    ? productionText(next)
                                                                    : settings()
                                                                            .messages()
                                                                            .getString(
                                                                                    "production-enabled")));
                                        }));
    }

    public boolean directory(
            Player player,
            SpawnerDirectory request,
            java.util.function.Consumer<MysqlStore.OwnerPage> result) {
        if (!player.getUniqueId().equals(request.player())
                || !plugin.hasPermission(player, "easyspawners.use")
                || !plugin.hasPermission(player, "easyspawners.menu")) {
            messages.send(player, "no-permission");
            return false;
        }
        if (!store.healthy()) {
            messages.send(player, "not-ready");
            return false;
        }
        if (directoryQueries.size() >= 64 || !directoryQueries.add(request.player())) {
            messages.send(player, "busy");
            return false;
        }
        io.submit(() -> store.directory(request))
                .whenComplete(
                        (page, failure) ->
                                plugin.main(
                                        () -> {
                                            directoryQueries.remove(request.player());
                                            if (!player.isOnline()
                                                    || !plugin.hasPermission(
                                                            player, "easyspawners.use")
                                                    || !plugin.hasPermission(
                                                            player, "easyspawners.menu")) return;
                                            if (failure != null) {
                                                plugin.failure(
                                                        "Spawner-Menüübersicht konnte nicht gelesen werden",
                                                        failure);
                                                messages.send(player, "failed");
                                                result.accept(null);
                                                return;
                                            }
                                            var current =
                                                    page.entries().stream()
                                                            .map(
                                                                    saved -> {
                                                                        Entry loaded =
                                                                                entries.get(
                                                                                        saved.id());
                                                                        return loaded == null
                                                                                ? saved
                                                                                : loaded.state;
                                                                    })
                                                            .filter(request::includes)
                                                            .toList();
                                            result.accept(
                                                    new MysqlStore.OwnerPage(current, page.more()));
                                        }));
        return true;
    }

    public void owned(org.bukkit.command.CommandSender sender, UUID owner, int page) {
        if (!store.healthy()) { messages.send(sender, "not-ready"); return; }
        if (!ownerQueries.add(owner)) { messages.send(sender, "busy"); return; }
        io.submit(() -> store.owned(owner, page, 12))
                .whenComplete(
                        (result, failure) ->
                                plugin.main(
                                        () -> {
                                            ownerQueries.remove(owner);
                                            if (sender instanceof Player player
                                                    && (!player.isOnline()
                                                            || !plugin.hasPermission(
                                                                    player, "easyspawners.use")
                                                            || (!player.getUniqueId().equals(owner)
                                                                    && !plugin.hasPermission(
                                                                            player,
                                                                            "easyspawners.admin"))))
                                                return;
                                            if (failure != null) {
                                                plugin.failure(
                                                        "Spawnerübersicht konnte nicht gelesen werden",
                                                        failure);
                                                messages.send(sender, "failed");
                                                return;
                                            }
                                            messages.send(
                                                    sender,
                                                    "owned-title",
                                                    Map.of(
                                                            "page",
                                                            page,
                                                            "more",
                                                            result.more() ? "ja" : "nein"));
                                            if (result.entries().isEmpty())
                                                messages.send(sender, "owned-empty");
                                            for (SpawnerState persisted : result.entries()) {
                                                Entry loaded = entries.get(persisted.id());
                                                SpawnerState state =
                                                        loaded == null ? persisted : loaded.state;
                                                if (!owner.equals(state.owner())) continue;
                                                var world =
                                                        Bukkit.getWorld(state.position().world());
                                                messages.send(
                                                        sender,
                                                        "owned-entry",
                                                        Map.of(
                                                                "id",
                                                                state.id(),
                                                                "name",
                                                                state.label().isEmpty()
                                                                        ? state.type()
                                                                        : state.label(),
                                                                "type",
                                                                state.type(),
                                                                "count",
                                                                state.count(),
                                                                "amount",
                                                                state.total(),
                                                                "world",
                                                                world == null
                                                                        ? state.position().world()
                                                                        : world.getName(),
                                                                "x",
                                                                state.position().x(),
                                                                "y",
                                                                state.position().y(),
                                                                "z",
                                                                state.position().z(),
                                                                "state",
                                                                productionText(state)));
                                            }
                                        }));
    }

    public void transferOwner(Player owner, Player recipient, Entry entry, SpawnerState offered) {
        if (!allowed(owner, entry, true) || !recipient.isOnline() || !plugin.hasPermission(recipient, "easyspawners.use")
                || !entry.state.sameOwnership(offered) || !recipient.getWorld().getUID().equals(entry.state.position().world())
                || entry.state.position().distanceSquared(recipient.getX(), recipient.getY(), recipient.getZ()) > 64) {
            messages.send(recipient, "handover-invalid"); return;
        }
        var block = block(entry.state);
        if (block == null || !plugin.worldListener().canInteract(owner, block.getBlock()) || !plugin.worldListener().canInteract(recipient, block.getBlock())) return;
        SpawnerState next = entry.state.transferTo(recipient.getUniqueId(), recipient.getName());
        SpawnerState persisted = entry.persisted;
        entry.busy = true;
        io.submit(() -> { store.save(List.of(new MysqlStore.Change(persisted, next))); return null; }).whenComplete((unused, failure) -> plugin.main(() -> {
            entry.busy = false;
            if (failure != null) { entry.failed = true; plugin.failure("Besitzerübergabe konnte nicht gespeichert werden", failure); messages.send(recipient, "failed"); return; }
            entry.state = next; entry.persisted = next;
            try { if (entry.loaded) write(entry); else remove(entry); }
            catch (RuntimeException error) { entry.failed = true; plugin.failure("Besitzer gespeichert, aber Spawnerblock noch nicht aktualisiert", error); }
            messages.send(owner, "handover-done", Map.of("player", recipient.getName()));
            messages.send(recipient, "handover-received", Map.of("player", owner.getName()));
            plugin.getSLF4JLogger().info("{} übergibt Spawner {} an {}. Bestand und Guthaben bleiben erhalten; Freigaben entfernt.", owner.getUniqueId(), next.id(), recipient.getUniqueId());
        }));
    }

    public Map<String, Object> stats() {
        return Map.of(
                "status",
                store.healthy() ? "bereit" : "MySQL pausiert",
                "loaded",
                positions.size(),
                "active",
                active,
                "queue",
                io.pending(),
                "sales",
                sales.size(),
                "transfers",
                transfers.size());
    }

    public List<Transfer> transfers() {
        return List.copyOf(transfers.values());
    }

    public List<UUID> sales() {
        return List.copyOf(sales.keySet());
    }

    public void resolve(UUID id, boolean accept, java.util.function.Consumer<Boolean> finished) {
        Transfer transfer = transfers.get(id);
        if (transfer == null
                || entries.values().stream()
                        .anyMatch(e -> e.busy && e.state.id().equals(transfer.spawnerId()))) {
            finished.accept(false);
            return;
        }
        SpawnerState reference = transfer.before() == null ? transfer.after() : transfer.before();
        var position = reference.position();
        var world = Bukkit.getWorld(position.world());
        if (world == null || !world.isChunkLoaded(position.chunkX(), position.chunkZ())) {
            finished.accept(false);
            return;
        }
        Block target = world.getBlockAt(position.x(), position.y(), position.z());
        if (!target.getType().isAir()
                && (!(target.getState() instanceof CreatureSpawner current)
                        || !reference.id().equals(items.id(current)))) {
            finished.accept(false);
            return;
        }
        SpawnerState desired = accept ? transfer.after() : transfer.before();
        // Die bewusst bestätigte Weltkorrektur erfolgt vor dem Journalabschluss.
        // Ein erneuter Absturz lässt den Vorgang dadurch weiterhin prüfbar offen.
        if (desired == null) target.setType(Material.AIR, false);
        else {
            target.setType(Material.SPAWNER, false);
            items.write((CreatureSpawner) target.getState(), desired, true);
        }
        Entry affected = entries.get(transfer.spawnerId());
        if (affected != null) affected.busy = true;
        io.submit(() -> store.resolve(transfer, accept))
                .whenComplete(
                        (state, failure) ->
                                plugin.main(
                                        () -> {
                                            if (affected != null) affected.busy = false;
                                            if (failure != null) {
                                                if (affected != null) affected.failed = true;
                                                plugin.failure(
                                                        "Manuelle Wiederherstellung fehlgeschlagen",
                                                        failure);
                                                finished.accept(false);
                                                return;
                                            }
                                            transfers.remove(id);
                                            Entry entry = entries.get(transfer.spawnerId());
                                            if (entry != null) {
                                                if (state == null) remove(entry);
                                                else {
                                                    entry.state = state;
                                                    entry.persisted = state;
                                                    entry.failed = false;
                                                    write(entry);
                                                }
                                            } else if (state != null) put(new Entry(state, state));
                                            finished.accept(true);
                                        }));
    }

    public void shutdown() {
        List<MysqlStore.Change> changes =
                entries.values().stream()
                        .filter(e -> !e.busy && !e.failed && e.state != e.persisted)
                        .map(e -> new MysqlStore.Change(e.persisted, e.state))
                        .toList();
        if (!changes.isEmpty())
            io.submit(
                            () -> {
                                store.save(changes);
                                return null;
                            })
                    .exceptionally(
                            failure -> {
                                plugin.failure("Abschließender Checkpoint fehlgeschlagen", failure);
                                return null;
                            });
    }
}
