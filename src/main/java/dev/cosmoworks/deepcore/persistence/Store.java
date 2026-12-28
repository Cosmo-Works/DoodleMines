package dev.cosmoworks.deepcore.persistence;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import dev.cosmoworks.deepcore.model.Ore;
import dev.cosmoworks.deepcore.model.PlayerStats;
import dev.cosmoworks.deepcore.model.Snapshot;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.LongAdder;

public final class Store implements AutoCloseable {

    private final HikariDataSource pool;
    private final LongAdder queries = new LongAdder();
    private final LongAdder elapsed = new LongAdder();

    public Store() {
        this(config(System.getenv()));
    }

    Store(HikariConfig config) {
        pool = new HikariDataSource(config);

        try (var connection = pool.getConnection(); var statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS deepcore_players (
                        id uuid PRIMARY KEY,
                        name text NOT NULL,
                        coins bigint NOT NULL DEFAULT 0 CHECK (coins >= 0),
                        level integer NOT NULL DEFAULT 1 CHECK (level BETWEEN 1 AND 5),
                        mined bigint NOT NULL DEFAULT 0,
                        coal bigint NOT NULL DEFAULT 0,
                        iron bigint NOT NULL DEFAULT 0,
                        gold bigint NOT NULL DEFAULT 0,
                        diamond bigint NOT NULL DEFAULT 0,
                        emerald bigint NOT NULL DEFAULT 0
                    );
                    CREATE UNIQUE INDEX IF NOT EXISTS deepcore_names ON deepcore_players (lower(name));
                    CREATE TABLE IF NOT EXISTS deepcore_discoveries (
                        id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                        player_id uuid NOT NULL REFERENCES deepcore_players (id),
                        ore text NOT NULL,
                        found_at timestamptz NOT NULL DEFAULT now()
                    )
                    """);
        } catch (SQLException e) {
            close();
            throw failure(e);
        }
    }

    static HikariConfig config(Map<String, String> env) {
        String host = env.getOrDefault("DB_HOST", "127.0.0.1");
        String ssl = env.getOrDefault("DB_SSLMODE", "verify-full");

        validateTarget(host, ssl);

        int port = Integer.parseInt(env.getOrDefault("DB_PORT", "55432"));
        String database = env.getOrDefault("DB_NAME", "deepcore");

        if (port < 1 || port > 65535 || !database.matches("[A-Za-z0-9_-]+")) {
            throw new IllegalArgumentException("Invalid DB_PORT or DB_NAME");
        }

        String password = env.get("DB_PASSWORD");
        if (password == null || password.isBlank()) {
            throw new IllegalArgumentException("Set DB_PASSWORD before starting Doodle Mines");
        }

        var config = new HikariConfig();
        config.setJdbcUrl("jdbc:postgresql://" + host + ":" + port + "/" + database);
        config.setUsername(env.getOrDefault("DB_USER", "deepcore"));
        config.setPassword(password);
        config.addDataSourceProperty("sslmode", ssl);
        config.addDataSourceProperty("sslfactory", "org.postgresql.ssl.DefaultJavaSSLFactory");
        config.addDataSourceProperty("socketTimeout", "10");
        config.addDataSourceProperty("connectTimeout", "5");
        config.setMaximumPoolSize(4);
        config.setMinimumIdle(1);
        config.setConnectionTimeout(5000);

        return config;
    }

    static void validateTarget(String host, String ssl) {
        boolean local = Set.of("127.0.0.1", "localhost", "db").contains(host);
        if (!host.matches("[A-Za-z0-9.-]+") || !(ssl.equals("verify-full") || local && ssl.equals("disable"))) {
            throw new IllegalArgumentException("Use a single DB_HOST and verify-full for remote PostgreSQL");
        }
    }

    public PlayerStats join(UUID id, String name) {
        return query("""
                INSERT INTO deepcore_players (id, name) VALUES (?, ?)
                ON CONFLICT (id) DO UPDATE SET name = excluded.name RETURNING *
                """, Store::player, id, name);
    }

    public PlayerStats mine(UUID id, Ore ore) {
        String column = ore.name().toLowerCase(Locale.ROOT);
        return query("""
                WITH mined AS (
                    UPDATE deepcore_players SET coins = coins + level * ?, mined = mined + 1, %1$s = %1$s + 1
                    WHERE id = ? RETURNING *
                ), discovery AS (
                    INSERT INTO deepcore_discoveries (player_id, ore)
                    SELECT id, ? FROM mined WHERE ? IN ('DIAMOND', 'EMERALD')
                )
                SELECT * FROM mined
                """.formatted(column), Store::player, ore.value(), id, ore.name(), ore.name());
    }

    public PlayerStats upgrade(UUID id) {
        var updated = query("""
                UPDATE deepcore_players SET coins = coins - 100 * level * level, level = level + 1
                WHERE id = ? AND level < 5 AND coins >= 100 * level * level RETURNING *
                """, Store::player, id);
        return updated != null ? updated : query("SELECT * FROM deepcore_players WHERE id = ?", Store::player, id);
    }

    public PlayerStats find(String name) {
        return query("SELECT * FROM deepcore_players WHERE lower(name) = lower(?)", Store::player, name);
    }

    public Snapshot snapshot() {
        var leaders = new ArrayList<PlayerStats>();
        long total = query("""
                SELECT *, sum(mined) OVER () AS total FROM deepcore_players ORDER BY mined DESC, name LIMIT 10
                """, rows -> {
            long mined = 0;
            while (rows.next()) {
                mined = rows.getLong("total");
                leaders.add(readPlayer(rows));
            }
            return mined;
        });

        var discoveries = query("""
                SELECT p.name, d.ore, d.found_at FROM deepcore_discoveries d
                JOIN deepcore_players p ON p.id = d.player_id ORDER BY d.id DESC LIMIT 10
                """, rows -> {
            var recent = new ArrayList<Snapshot.Discovery>();
            while (rows.next()) {
                recent.add(new Snapshot.Discovery(rows.getString(1), Ore.valueOf(rows.getString(2)),
                        rows.getTimestamp(3).getTime()));
            }
            return recent;
        });

        var metrics = pool.getHikariPoolMXBean();
        long count = queries.sum();

        return new Snapshot(total, List.copyOf(leaders), List.copyOf(discoveries), count, elapsed.sum() / 1e6 / count, metrics.getActiveConnections(), metrics.getIdleConnections());
    }

    private static PlayerStats player(ResultSet rows) throws SQLException {
        return rows.next() ? readPlayer(rows) : null;
    }

    private static PlayerStats readPlayer(ResultSet rows) throws SQLException {
        var inventory = new EnumMap<Ore, Long>(Ore.class);
        for (Ore ore : Ore.values()) {
            inventory.put(ore, rows.getLong(ore.name().toLowerCase(Locale.ROOT)));
        }

        return new PlayerStats(rows.getObject("id", UUID.class), rows.getString("name"), rows.getLong("coins"), rows.getInt("level"), rows.getLong("mined"), Map.copyOf(inventory));
    }

    private <T> T query(String sql, Reader<T> reader, Object... args) {
        try (Connection connection = pool.getConnection(); var statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                statement.setObject(i + 1, args[i]);
            }
            long start = System.nanoTime();
            try (var rows = statement.executeQuery()) {
                T result = reader.read(rows);
                elapsed.add(System.nanoTime() - start);
                queries.increment();
                return result;
            }
        } catch (SQLException e) {
            throw failure(e);
        }
    }

    private static IllegalStateException failure(SQLException e) {
        return new IllegalStateException("PostgreSQL operation failed (SQLSTATE " + e.getSQLState() + ")");
    }

    @Override
    public void close() {
        pool.close();
    }

    private interface Reader<T> {
        T read(ResultSet rows) throws SQLException;
    }
}
