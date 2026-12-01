package de.lightrixx.easyspawners.storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import de.lightrixx.easyspawners.core.MysqlKonfiguration;
import de.lightrixx.easyspawners.model.BlockPosition;
import de.lightrixx.easyspawners.model.Sale;
import de.lightrixx.easyspawners.model.SpawnerDirectory;
import de.lightrixx.easyspawners.model.SpawnerState;
import de.lightrixx.easyspawners.model.Transfer;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

/** Sämtliche Methoden laufen auf der begrenzten I/O-Warteschlange. */
public final class MysqlStore implements AutoCloseable {
    private final DataSource source;
    private final String instance;
    private final String session = UUID.randomUUID().toString();
    private volatile boolean healthy;

    public record Change(SpawnerState before, SpawnerState after) {}

    public record Recovery(List<Sale> sales, List<Transfer> transfers) {}

    @FunctionalInterface
    private interface Work<T> {
        T run(Connection connection) throws Exception;
    }

    public MysqlStore(MysqlKonfiguration db, UUID instanceId) {
        HikariConfig pool = new HikariConfig();
        pool.setJdbcUrl(db.jdbcUrl());
        pool.setUsername(db.username());
        pool.setPassword(db.password());
        pool.setDriverClassName("com.mysql.cj.jdbc.Driver");
        pool.setMaximumPoolSize(db.poolSize());
        pool.setMinimumIdle(1);
        pool.setConnectionTimeout(10000);
        pool.setValidationTimeout(3000);
        pool.setPoolName("EasySpawners-MySQL");
        source = new HikariDataSource(pool);
        instance = instanceId.toString();
    }

    public MysqlStore(DataSource source, UUID instance) {
        this.source = source;
        this.instance = instance.toString();
    }

    public boolean healthy() {
        return healthy;
    }

    public void unavailable() {
        healthy = false;
    }

    public void initialize() throws Exception {
        try (Connection c = source.getConnection();
                var s = c.createStatement()) {
            String end = " ENGINE=InnoDB DEFAULT CHARSET=utf8mb4";
            for (String ddl :
                    new String[] {
                        "CREATE TABLE IF NOT EXISTS es_meta (name VARCHAR(64) PRIMARY KEY,value_text VARCHAR(128) NOT NULL)",
                        "CREATE TABLE IF NOT EXISTS es_instance (id CHAR(36) PRIMARY KEY,session_id CHAR(36) NOT NULL,heartbeat BIGINT NOT NULL)",
                        "CREATE TABLE IF NOT EXISTS es_spawner (id CHAR(36) PRIMARY KEY,instance_id CHAR(36) NOT NULL,world_id CHAR(36) NOT NULL,x INT NOT NULL,y INT NOT NULL,z INT NOT NULL,chunk_x INT NOT NULL,chunk_z INT NOT NULL,type_id VARCHAR(48) NOT NULL,units INT NOT NULL,owner_id CHAR(36),owner_name VARCHAR(64) NOT NULL,credit DOUBLE NOT NULL,remaining_ticks INT NOT NULL,revision BIGINT NOT NULL,UNIQUE KEY es_position(instance_id,world_id,x,y,z),KEY es_chunk(instance_id,world_id,chunk_x,chunk_z))",
                        "CREATE TABLE IF NOT EXISTS es_stock (spawner_id CHAR(36) NOT NULL,material VARCHAR(64) NOT NULL,quantity BIGINT NOT NULL,PRIMARY KEY(spawner_id,material),FOREIGN KEY(spawner_id) REFERENCES es_spawner(id) ON DELETE CASCADE)",
                        "CREATE TABLE IF NOT EXISTS es_trust (spawner_id CHAR(36) NOT NULL,player_id CHAR(36) NOT NULL,PRIMARY KEY(spawner_id,player_id),FOREIGN KEY(spawner_id) REFERENCES es_spawner(id) ON DELETE CASCADE)",
                        "CREATE TABLE IF NOT EXISTS es_settings (spawner_id CHAR(36) PRIMARY KEY,label VARCHAR(32) NOT NULL,paused BOOLEAN NOT NULL,FOREIGN KEY(spawner_id) REFERENCES es_spawner(id) ON DELETE CASCADE)",
                        "CREATE TABLE IF NOT EXISTS es_sale (id CHAR(36) PRIMARY KEY,instance_id CHAR(36) NOT NULL,spawner_id CHAR(36) NOT NULL,actor_id CHAR(36) NOT NULL,total DECIMAL(30,8) NOT NULL,before_snapshot LONGTEXT NOT NULL,status VARCHAR(16) NOT NULL,created_at BIGINT NOT NULL,KEY es_pending_sale(instance_id,status))",
                        "CREATE TABLE IF NOT EXISTS es_payment (id CHAR(36) PRIMARY KEY,sale_id CHAR(36) NOT NULL,recipient CHAR(36) NOT NULL,player_name VARCHAR(64) NOT NULL,amount DECIMAL(30,8) NOT NULL,paid BOOLEAN NOT NULL,sort_order INT NOT NULL,FOREIGN KEY(sale_id) REFERENCES es_sale(id))",
                        "CREATE TABLE IF NOT EXISTS es_transfer (id CHAR(36) PRIMARY KEY,instance_id CHAR(36) NOT NULL,spawner_id CHAR(36) NOT NULL,actor_id CHAR(36) NOT NULL,operation VARCHAR(32) NOT NULL,before_snapshot LONGTEXT,after_snapshot LONGTEXT,description VARCHAR(512) NOT NULL,status VARCHAR(16) NOT NULL,created_at BIGINT NOT NULL,KEY es_pending_transfer(instance_id,status))"
                    }) s.execute(ddl + end);
            try (var query =
                            c.prepareStatement(
                                    "SELECT value_text FROM es_meta WHERE name='schema_version'");
                    var rows = query.executeQuery()) {
                if (rows.next() && !rows.getString(1).equals("1"))
                    throw new SQLException("Nicht unterstützte Datenbankschemaversion.");
            }
            s.executeUpdate(
                    "INSERT IGNORE INTO es_meta(name,value_text) VALUES('schema_version','1')");
            boolean ownerIndex = false;
            try (var indexes = c.getMetaData().getIndexInfo(c.getCatalog(), null, "es_spawner", false, false)) {
                while (indexes.next()) if ("es_owner".equalsIgnoreCase(indexes.getString("INDEX_NAME"))) ownerIndex = true;
            }
            if (!ownerIndex) s.executeUpdate("CREATE INDEX es_owner ON es_spawner(instance_id,owner_id,id)");
            boolean trustIndex = false;
            try (var indexes =
                    c.getMetaData().getIndexInfo(c.getCatalog(), null, "es_trust", false, false)) {
                while (indexes.next())
                    if ("es_trust_player".equalsIgnoreCase(indexes.getString("INDEX_NAME")))
                        trustIndex = true;
            }
            if (!trustIndex)
                s.executeUpdate("CREATE INDEX es_trust_player ON es_trust(player_id,spawner_id)");
        }
        try (Connection c = source.getConnection()) {
            c.setAutoCommit(false);
            try {
                try (var query =
                        c.prepareStatement(
                                "SELECT session_id,heartbeat FROM es_instance WHERE id=? FOR UPDATE")) {
                    query.setString(1, instance);
                    try (var rows = query.executeQuery()) {
                        if (rows.next()) {
                            if (rows.getLong(2) > System.currentTimeMillis() - 60000
                                    && !rows.getString(1).equals(session)) {
                                throw new SQLException(
                                        "Instanzkennung wird bereits von einem anderen Server verwendet.");
                            }
                            try (var update =
                                    c.prepareStatement(
                                            "UPDATE es_instance SET session_id=?,heartbeat=? WHERE id=?")) {
                                update.setString(1, session);
                                update.setLong(2, System.currentTimeMillis());
                                update.setString(3, instance);
                                update.executeUpdate();
                            }
                        } else {
                            try (var insert =
                                    c.prepareStatement(
                                            "INSERT INTO es_instance(id,session_id,heartbeat) VALUES(?,?,?)")) {
                                insert.setString(1, instance);
                                insert.setString(2, session);
                                insert.setLong(3, System.currentTimeMillis());
                                insert.executeUpdate();
                            }
                        }
                    }
                }
                c.commit();
                healthy = true;
            } catch (Exception failure) {
                rollback(c, failure);
                throw failure;
            }
        }
    }

    private <T> T tx(Work<T> work) throws Exception {
        try (Connection c = source.getConnection()) {
            c.setAutoCommit(false);
            try {
                try (var guard =
                        c.prepareStatement(
                                "SELECT session_id FROM es_instance WHERE id=? FOR UPDATE")) {
                    guard.setString(1, instance);
                    try (var row = guard.executeQuery()) {
                        if (!row.next() || !session.equals(row.getString(1)))
                            throw new SQLException("Instanz-Lease verloren.");
                    }
                }
                T value = work.run(c);
                c.commit();
                healthy = true;
                return value;
            } catch (Exception failure) {
                healthy = false;
                rollback(c, failure);
                throw failure;
            }
        } catch (SQLException failure) {
            healthy = false;
            throw failure;
        }
    }

    private static void rollback(Connection c, Exception failure) {
        try {
            c.rollback();
        } catch (SQLException rollbackFailure) {
            failure.addSuppressed(rollbackFailure);
        }
    }

    public void heartbeat() throws Exception {
        tx(
                c -> {
                    try (var s =
                            c.prepareStatement(
                                    "UPDATE es_instance SET heartbeat=? WHERE id=? AND session_id=?")) {
                        s.setLong(1, System.currentTimeMillis());
                        s.setString(2, instance);
                        s.setString(3, session);
                        s.executeUpdate();
                    }
                    return null;
                });
    }

    public void save(List<Change> changes) throws Exception {
        tx(
                c -> {
                    for (Change change : changes) mutate(c, change.before(), change.after());
                    return null;
                });
    }

    private void mutate(Connection c, SpawnerState before, SpawnerState after) throws SQLException {
        if (before != null
                && after != null
                && (!before.id().equals(after.id())
                        || !before.position().equals(after.position())
                        || !before.type().equals(after.type())
                        || after.revision() <= before.revision())) {
            throw new IllegalArgumentException("Unzulässiger Zustandswechsel.");
        }
        if (before == null) {
            try (var s =
                    c.prepareStatement(
                            "INSERT INTO es_spawner(id,instance_id,world_id,x,y,z,chunk_x,chunk_z,type_id,units,owner_id,owner_name,credit,remaining_ticks,revision) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
                var p = after.position();
                s.setString(1, after.id().toString());
                s.setString(2, instance);
                s.setString(3, p.world().toString());
                s.setInt(4, p.x());
                s.setInt(5, p.y());
                s.setInt(6, p.z());
                s.setInt(7, p.chunkX());
                s.setInt(8, p.chunkZ());
                s.setString(9, after.type());
                fields(s, 10, after);
                s.executeUpdate();
            }
        } else if (after == null) {
            try (var s =
                    c.prepareStatement(
                            "DELETE FROM es_spawner WHERE id=? AND instance_id=? AND revision=?")) {
                s.setString(1, before.id().toString());
                s.setString(2, instance);
                s.setLong(3, before.revision());
                changed(s);
            }
            return;
        } else {
            try (var s =
                    c.prepareStatement(
                            "UPDATE es_spawner SET units=?,owner_id=?,owner_name=?,credit=?,remaining_ticks=?,revision=? WHERE id=? AND instance_id=? AND revision=?")) {
                fields(s, 1, after);
                s.setString(7, before.id().toString());
                s.setString(8, instance);
                s.setLong(9, before.revision());
                changed(s);
            }
        }
        for (String table : new String[] {"es_stock", "es_trust", "es_settings"}) {
            try (var s = c.prepareStatement("DELETE FROM " + table + " WHERE spawner_id=?")) {
                s.setString(1, after.id().toString());
                s.executeUpdate();
            }
        }
        try (var s =
                c.prepareStatement(
                        "INSERT INTO es_stock(spawner_id,material,quantity) VALUES(?,?,?)")) {
            for (var item : after.stock().entrySet()) {
                s.setString(1, after.id().toString());
                s.setString(2, item.getKey());
                s.setLong(3, item.getValue());
                s.addBatch();
            }
            s.executeBatch();
        }
        try (var s = c.prepareStatement("INSERT INTO es_trust(spawner_id,player_id) VALUES(?,?)")) {
            for (UUID player : after.trusted()) {
                s.setString(1, after.id().toString());
                s.setString(2, player.toString());
                s.addBatch();
            }
            s.executeBatch();
        }
        // Additive Erweiterung: Bestehende Spawner und Journale behalten ihre Vorgabewerte.
        if (!after.label().isEmpty() || after.paused()) {
            try (var s =
                    c.prepareStatement(
                            "INSERT INTO es_settings(spawner_id,label,paused) VALUES(?,?,?)")) {
                s.setString(1, after.id().toString());
                s.setString(2, after.label());
                s.setBoolean(3, after.paused());
                s.executeUpdate();
            }
        }
    }

    private static void fields(PreparedStatement s, int offset, SpawnerState state)
            throws SQLException {
        s.setInt(offset, state.count());
        if (state.owner() == null) s.setNull(offset + 1, Types.VARCHAR);
        else s.setString(offset + 1, state.owner().toString());
        s.setString(offset + 2, state.ownerName());
        s.setDouble(offset + 3, state.credit());
        s.setInt(offset + 4, state.remainingTicks());
        s.setLong(offset + 5, state.revision());
    }

    private static void changed(PreparedStatement s) throws SQLException {
        if (s.executeUpdate() != 1)
            throw new SQLException("Spawner wurde parallel geändert oder entfernt.");
    }

    public SpawnerState load(UUID id) throws Exception {
        try (Connection c = source.getConnection()) {
            return load(c, id);
        }
    }

    private SpawnerState load(Connection c, UUID id) throws SQLException {
        try (var s = c.prepareStatement("SELECT * FROM es_spawner WHERE id=? AND instance_id=?")) {
            s.setString(1, id.toString());
            s.setString(2, instance);
            try (var r = s.executeQuery()) {
                return r.next() ? row(c, r) : null;
            }
        }
    }

    public List<SpawnerState> loadChunk(UUID world, int x, int z) throws Exception {
        try (Connection c = source.getConnection();
                var s =
                        c.prepareStatement(
                                "SELECT * FROM es_spawner WHERE instance_id=? AND world_id=? AND chunk_x=? AND chunk_z=?")) {
            s.setString(1, instance);
            s.setString(2, world.toString());
            s.setInt(3, x);
            s.setInt(4, z);
            var result = new ArrayList<SpawnerState>();
            try (var rows = s.executeQuery()) {
                while (rows.next()) result.add(row(c, rows));
            }
            return result;
        }
    }

    public record OwnerPage(List<SpawnerState> entries, boolean more) {
        public OwnerPage { entries = List.copyOf(entries); }
    }

    public OwnerPage owned(UUID player, int page, int size) throws Exception {
        if (player == null || page < 1 || page > 10000 || size < 1 || size > 50) throw new IllegalArgumentException("Ungültige Spawnerseite.");
        try (Connection c = source.getConnection();
             var query = c.prepareStatement("SELECT * FROM es_spawner WHERE instance_id=? AND owner_id=? ORDER BY id LIMIT ? OFFSET ?")) {
            query.setQueryTimeout(10);
            query.setString(1, instance); query.setString(2, player.toString());
            query.setInt(3, size + 1); query.setInt(4, Math.multiplyExact(page - 1, size));
            var result = new ArrayList<SpawnerState>();
            try (var rows = query.executeQuery()) { while (rows.next()) result.add(row(c, rows)); }
            boolean more = result.size() > size;
            return new OwnerPage(more ? result.subList(0, size) : result, more);
        }
    }

    public OwnerPage directory(SpawnerDirectory request) throws Exception {
        java.util.Objects.requireNonNull(request);
        String scope =
                request.scope() == SpawnerDirectory.Scope.OWNED
                        ? "s.owner_id=?"
                        : "s.owner_id IS NOT NULL AND s.owner_id<>? AND s.id IN (SELECT spawner_id FROM es_trust WHERE player_id=?)";
        String sql =
                "SELECT s.* FROM es_spawner s LEFT JOIN es_settings d ON d.spawner_id=s.id "
                        + "WHERE s.instance_id=? AND "
                        + scope
                        + " AND (LOWER(COALESCE(d.label,'')) LIKE ? ESCAPE '!' OR LOWER(s.type_id) LIKE ? ESCAPE '!') ORDER BY s.id LIMIT ? OFFSET ?";
        try (Connection c = source.getConnection();
                var query = c.prepareStatement(sql)) {
            query.setQueryTimeout(10);
            int parameter = 1;
            query.setString(parameter++, instance);
            query.setString(parameter++, request.player().toString());
            if (request.scope() == SpawnerDirectory.Scope.TRUSTED)
                query.setString(parameter++, request.player().toString());
            query.setString(parameter++, request.sqlSearch());
            query.setString(parameter++, request.sqlSearch());
            query.setInt(parameter++, SpawnerDirectory.PAGE_SIZE + 1);
            query.setInt(
                    parameter, Math.multiplyExact(request.page() - 1, SpawnerDirectory.PAGE_SIZE));
            var result = new ArrayList<SpawnerState>();
            try (var rows = query.executeQuery()) {
                while (rows.next()) result.add(row(c, rows));
            }
            boolean more = result.size() > SpawnerDirectory.PAGE_SIZE;
            return new OwnerPage(
                    more ? result.subList(0, SpawnerDirectory.PAGE_SIZE) : result, more);
        }
    }

    private static SpawnerState row(Connection c, ResultSet r) throws SQLException {
        UUID id = UUID.fromString(r.getString("id"));
        var stock = new HashMap<String, Long>();
        var trusted = new HashSet<UUID>();
        try (var s =
                c.prepareStatement("SELECT material,quantity FROM es_stock WHERE spawner_id=?")) {
            s.setQueryTimeout(10);
            s.setString(1, id.toString());
            try (var rows = s.executeQuery()) {
                while (rows.next()) stock.put(rows.getString(1), rows.getLong(2));
            }
        }
        try (var s = c.prepareStatement("SELECT player_id FROM es_trust WHERE spawner_id=?")) {
            s.setQueryTimeout(10);
            s.setString(1, id.toString());
            try (var rows = s.executeQuery()) {
                while (rows.next()) trusted.add(UUID.fromString(rows.getString(1)));
            }
        }
        String owner = r.getString("owner_id");
        String label = "";
        boolean paused = false;
        try (var s =
                c.prepareStatement("SELECT label,paused FROM es_settings WHERE spawner_id=?")) {
            s.setQueryTimeout(10);
            s.setString(1, id.toString());
            try (var rows = s.executeQuery()) {
                if (rows.next()) {
                    label = rows.getString(1);
                    paused = rows.getBoolean(2);
                }
            }
        }
        return new SpawnerState(
                id,
                new BlockPosition(
                        UUID.fromString(r.getString("world_id")),
                        r.getInt("x"),
                        r.getInt("y"),
                        r.getInt("z")),
                r.getString("type_id"),
                r.getInt("units"),
                owner == null ? null : UUID.fromString(owner),
                r.getString("owner_name"),
                trusted,
                stock,
                r.getDouble("credit"),
                r.getInt("remaining_ticks"),
                r.getLong("revision"),
                label,
                paused);
    }

    public void transfer(SpawnerState persisted, Transfer transfer) throws Exception {
        tx(
                c -> {
                    mutate(c, persisted, transfer.after());
                    try (var s =
                            c.prepareStatement(
                                    "INSERT INTO es_transfer(id,instance_id,spawner_id,actor_id,operation,before_snapshot,after_snapshot,description,status,created_at) VALUES(?,?,?,?,?,?,?,?,?,?)")) {
                        s.setString(1, transfer.id().toString());
                        s.setString(2, instance);
                        s.setString(3, transfer.spawnerId().toString());
                        s.setString(4, transfer.actor().toString());
                        s.setString(5, transfer.operation());
                        s.setString(6, StateCodec.encode(transfer.before()));
                        s.setString(7, StateCodec.encode(transfer.after()));
                        s.setString(8, transfer.description());
                        s.setString(9, "PENDING");
                        s.setLong(10, transfer.created());
                        s.executeUpdate();
                    }
                    return null;
                });
    }

    public SpawnerState resolve(Transfer transfer, boolean accept) throws Exception {
        return tx(
                c -> {
                    try (var s =
                            c.prepareStatement(
                                    "SELECT status FROM es_transfer WHERE id=? AND instance_id=? FOR UPDATE")) {
                        s.setString(1, transfer.id().toString());
                        s.setString(2, instance);
                        try (var r = s.executeQuery()) {
                            if (!r.next() || !r.getString(1).equals("PENDING"))
                                throw new SQLException("Vorgang bereits abgeschlossen.");
                        }
                    }
                    SpawnerState result = transfer.after();
                    if (!accept) {
                        var before = transfer.before();
                        result =
                                before == null
                                        ? null
                                        : new SpawnerState(
                                                before.id(),
                                                before.position(),
                                                before.type(),
                                                before.count(),
                                                before.owner(),
                                                before.ownerName(),
                                                before.trusted(),
                                                before.stock(),
                                                before.credit(),
                                                before.remainingTicks(),
                                                Math.max(
                                                                before.revision(),
                                                                transfer.after() == null
                                                                        ? 0
                                                                        : transfer.after()
                                                                                .revision())
                                                        + 1,
                                                before.label(),
                                                before.paused());
                        mutate(c, transfer.after(), result);
                    }
                    try (var s =
                            c.prepareStatement(
                                    "UPDATE es_transfer SET status=? WHERE id=? AND instance_id=?")) {
                        s.setString(1, accept ? "DONE" : "ROLLED_BACK");
                        s.setString(2, transfer.id().toString());
                        s.setString(3, instance);
                        s.executeUpdate();
                    }
                    return result;
                });
    }

    public void beginSale(SpawnerState persisted, SpawnerState current, Sale sale)
            throws Exception {
        tx(
                c -> {
                    mutate(c, persisted, current.withStock(Map.of()));
                    try (var s =
                            c.prepareStatement(
                                    "INSERT INTO es_sale(id,instance_id,spawner_id,actor_id,total,before_snapshot,status,created_at) VALUES(?,?,?,?,?,?,?,?)")) {
                        s.setString(1, sale.id().toString());
                        s.setString(2, instance);
                        s.setString(3, current.id().toString());
                        s.setString(4, sale.actor().toString());
                        s.setBigDecimal(5, sale.total());
                        s.setString(6, StateCodec.encode(current));
                        s.setString(7, "PENDING");
                        s.setLong(8, sale.created());
                        s.executeUpdate();
                    }
                    try (var s =
                            c.prepareStatement(
                                    "INSERT INTO es_payment(id,sale_id,recipient,player_name,amount,paid,sort_order) VALUES(?,?,?,?,?,?,?)")) {
                        int order = 0;
                        for (var payment : sale.payments()) {
                            s.setString(1, payment.transactionId().toString());
                            s.setString(2, sale.id().toString());
                            s.setString(3, payment.recipient().toString());
                            s.setString(4, payment.name());
                            s.setBigDecimal(5, payment.amount());
                            s.setBoolean(6, false);
                            s.setInt(7, order++);
                            s.addBatch();
                        }
                        s.executeBatch();
                    }
                    return null;
                });
    }

    public Sale sale(UUID id) throws Exception {
        try (Connection c = source.getConnection()) {
            return sale(c, id);
        }
    }

    private Sale sale(Connection c, UUID id) throws SQLException {
        try (var s = c.prepareStatement("SELECT * FROM es_sale WHERE id=? AND instance_id=?")) {
            s.setString(1, id.toString());
            s.setString(2, instance);
            try (var r = s.executeQuery()) {
                if (!r.next()) return null;
                var payments = new ArrayList<Sale.Payment>();
                try (var p =
                        c.prepareStatement(
                                "SELECT * FROM es_payment WHERE sale_id=? ORDER BY sort_order")) {
                    p.setString(1, id.toString());
                    try (var rows = p.executeQuery()) {
                        while (rows.next())
                            payments.add(
                                    new Sale.Payment(
                                            UUID.fromString(rows.getString("id")),
                                            UUID.fromString(rows.getString("recipient")),
                                            rows.getString("player_name"),
                                            rows.getBigDecimal("amount"),
                                            rows.getBoolean("paid")));
                    }
                }
                return new Sale(
                        id,
                        UUID.fromString(r.getString("spawner_id")),
                        UUID.fromString(r.getString("actor_id")),
                        r.getBigDecimal("total"),
                        StateCodec.decode(r.getString("before_snapshot")).stock(),
                        payments,
                        r.getString("status"),
                        r.getLong("created_at"));
            }
        }
    }

    public void paid(UUID saleId, UUID transaction) throws Exception {
        tx(
                c -> {
                    try (var s =
                            c.prepareStatement(
                                    "UPDATE es_payment SET paid=TRUE WHERE id=? AND sale_id=? AND EXISTS (SELECT 1 FROM es_sale WHERE es_sale.id=es_payment.sale_id AND es_sale.instance_id=?)")) {
                        s.setString(1, transaction.toString());
                        s.setString(2, saleId.toString());
                        s.setString(3, instance);
                        changed(s);
                    }
                    return null;
                });
    }

    public void finishSale(UUID id) throws Exception {
        tx(
                c -> {
                    Sale sale = sale(c, id);
                    if (sale == null || !sale.allPaid())
                        throw new SQLException("Teilzahlungen offen.");
                    saleStatus(c, id, "DONE");
                    return null;
                });
    }

    public SpawnerState restoreSale(UUID id) throws Exception {
        return tx(
                c -> {
                    Sale sale = sale(c, id);
                    if (sale == null || !sale.status().equals("PENDING") || sale.anyPaid())
                        throw new SQLException("Verkauf darf nicht zurückgesetzt werden.");
                    var current = load(c, sale.spawnerId());
                    if (current == null) throw new SQLException("Reservierter Spawner fehlt.");
                    var stock = new HashMap<>(current.stock());
                    sale.reserved()
                            .forEach((key, value) -> stock.merge(key, value, Math::addExact));
                    var next = current.withStock(stock);
                    mutate(c, current, next);
                    saleStatus(c, id, "RESTORED");
                    return next;
                });
    }

    private void saleStatus(Connection c, UUID id, String status) throws SQLException {
        try (var s =
                c.prepareStatement("UPDATE es_sale SET status=? WHERE id=? AND instance_id=?")) {
            s.setString(1, status);
            s.setString(2, id.toString());
            s.setString(3, instance);
            changed(s);
        }
    }

    public Recovery recovery() throws Exception {
        try (Connection c = source.getConnection()) {
            var saleIds = new ArrayList<UUID>();
            var transfers = new ArrayList<Transfer>();
            try (var s =
                    c.prepareStatement(
                            "SELECT id FROM es_sale WHERE instance_id=? AND status='PENDING' ORDER BY created_at")) {
                s.setString(1, instance);
                try (var r = s.executeQuery()) {
                    while (r.next()) saleIds.add(UUID.fromString(r.getString(1)));
                }
            }
            try (var s =
                    c.prepareStatement(
                            "SELECT * FROM es_transfer WHERE instance_id=? AND status='PENDING' ORDER BY created_at")) {
                s.setString(1, instance);
                try (var r = s.executeQuery()) {
                    while (r.next())
                        transfers.add(
                                new Transfer(
                                        UUID.fromString(r.getString("id")),
                                        UUID.fromString(r.getString("actor_id")),
                                        r.getString("operation"),
                                        StateCodec.decode(r.getString("before_snapshot")),
                                        StateCodec.decode(r.getString("after_snapshot")),
                                        r.getString("description"),
                                        r.getLong("created_at")));
                }
            }
            var sales = new ArrayList<Sale>();
            for (UUID id : saleIds) sales.add(sale(c, id));
            return new Recovery(sales, transfers);
        }
    }

    @Override
    public void close() throws Exception {
        try {
            tx(
                    c -> {
                        try (var s =
                                c.prepareStatement(
                                        "DELETE FROM es_instance WHERE id=? AND session_id=?")) {
                            s.setString(1, instance);
                            s.setString(2, session);
                            s.executeUpdate();
                        }
                        return null;
                    });
        } finally {
            if (source instanceof HikariDataSource pool) pool.close();
        }
    }
}
