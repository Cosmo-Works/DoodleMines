package dev.cosmoworks.deepcore.model;

import java.util.Map;
import java.util.UUID;

public record PlayerStats(UUID id, String name, long coins, int level, long mined, Map<Ore, Long> inventory) {

    public long upgradeCost() {
        return level == 5 ? 0 : 100L * level * level;
    }

}
