package dev.cosmoworks.deepcore.persistence;

import dev.cosmoworks.deepcore.model.Ore;
import dev.cosmoworks.deepcore.model.PlayerStats;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "TEST_DB_PORT", matches = "[0-9]+")
class StorePostgresTest {

    @Test
    void persistsProgressWithoutLostUpdatesOrDoubleSpending() throws Exception {

        var env = System.getenv();
        var config = Store.config(Map.of(
                "DB_PORT", env.get("TEST_DB_PORT"),
                "DB_NAME", env.getOrDefault("TEST_DB_NAME", "deepcore"),
                "DB_USER", env.getOrDefault("TEST_DB_USER", "deepcore"),
                "DB_PASSWORD", env.get("TEST_DB_PASSWORD"),
                "DB_SSLMODE", "disable"
        ));

        var schema = "test_" + UUID.randomUUID().toString().replace("-", "");
        var id = UUID.randomUUID();
        try (var db = DriverManager.getConnection(config.getJdbcUrl(), config.getUsername(), config.getPassword()); var sql = db.createStatement()) {

            sql.execute("CREATE SCHEMA " + schema);
            config.setSchema(schema);

            try {
                try (var store = new Store(config)) {

                    assertNull(store.find("Absent"));

                    var initial = store.join(id, "Miner");

                    assertEquals(initial, store.upgrade(id));

                    try (var workers = Executors.newFixedThreadPool(4)) {
                        var tasks = new ArrayList<Future<PlayerStats>>();

                        for (int i = 0; i < 10; i++) {
                            tasks.add(workers.submit(() -> store.mine(id, Ore.DIAMOND)));
                        }

                        for (var task : tasks) {
                            task.get();
                        }
                        var first = workers.submit(() -> store.upgrade(id));
                        var second = workers.submit(() -> store.upgrade(id));

                        assertEquals(2, first.get().level());
                        assertEquals(2, second.get().level());
                    }

                    var stats = store.mine(id, Ore.COAL);
                    assertEquals(102, stats.coins());
                    assertEquals(10L, stats.inventory().get(Ore.DIAMOND));
                    assertEquals(1L, stats.inventory().get(Ore.COAL));
                    assertEquals(stats, store.find("mINer"));
                    assertEquals(stats, store.join(id, "Miner"));
                }

                try (var restarted = new Store(config)) {
                    var snapshot = restarted.snapshot();

                    assertEquals(11, snapshot.mined());
                    assertEquals(102, snapshot.leaders().getFirst().coins());
                    assertEquals(Ore.DIAMOND, snapshot.discoveries().getFirst().ore());
                    assertTrue(snapshot.discoveries().getFirst().time() > 0);
                }
            } finally {
                sql.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }
}
