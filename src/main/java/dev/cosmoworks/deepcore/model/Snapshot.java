package dev.cosmoworks.deepcore.model;

import java.util.List;

public record Snapshot(long mined, List<PlayerStats> leaders, List<Discovery> discoveries, long queries, double averageMs, int active, int idle) {

    public record Discovery(String name, Ore ore, long time) { }

}
