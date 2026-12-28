package dev.cosmoworks.deepcore.persistence;

import dev.cosmoworks.deepcore.model.Ore;
import dev.cosmoworks.deepcore.model.PlayerStats;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class StoreTest {

    @Test
    void oreValuesAndUpgradeCosts() {

        assertArrayEquals(new int[]{1, 3, 8, 20, 50}, Arrays.stream(Ore.values()).mapToInt(Ore::value).toArray());

        for (int level = 1; level <= 5; level++) {
            var stats = new PlayerStats(UUID.randomUUID(), "Miner", 0, level, 0, Map.of());
            assertEquals(level == 5 ? 0 : 100L * level * level, stats.upgradeCost());
        }
    }

    @Test
    void allowsPlaintextOnlyForExplicitLocalTargets() {
        for (String local : new String[]{"127.0.0.1", "localhost", "db"}) {
            assertDoesNotThrow(() -> Store.validateTarget(local, "disable"));
        }

        assertDoesNotThrow(() -> Store.validateTarget("example.org", "verify-full"));

        for (String host : new String[]{"example.org", "db.example.org", "localhost,example.org"}) {
            assertThrows(IllegalArgumentException.class, () -> Store.validateTarget(host, "disable"));
        }

        assertThrows(IllegalArgumentException.class, () -> Store.validateTarget("example.org", "prefer"));
    }
}
