package dev.cosmoworks.deepcore.model;

public enum Ore {

    COAL(1), IRON(3), GOLD(8), DIAMOND(20), EMERALD(50);

    private final int value;

    Ore(int value) {
        this.value = value;
    }

    public int value() {
        return value;
    }

}
