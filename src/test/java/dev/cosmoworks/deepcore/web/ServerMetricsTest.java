package dev.cosmoworks.deepcore.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ServerMetricsTest {

    @Test
    void measuresThroughputSeparatelyFromProcessingTime() {

        var metrics = new ServerMetrics(100);

        for (int i = 0; i < 50; i++) {
            metrics.tick(i % 2 == 0 ? 2 : 5);
        }

        var slow = metrics.sample(5_000_000_100L, 20, 0.125, 3 * 1024 * 1024);
        assertEquals(10, slow.tps());
        assertEquals(3.5, slow.mspt());
        assertEquals(12.5, slow.cpuPercent());
        assertEquals(3, slow.heapMiB());

        var stalled = metrics.sample(10_000_000_100L, 20, -1, 0);
        assertEquals(0, stalled.tps());
        assertNull(stalled.mspt());
        assertNull(stalled.cpuPercent());
    }

    @Test
    void capsCatchUpTicksAndOmitsInvalidReadings() {
        var metrics = new ServerMetrics(0);

        assertNull(metrics.sample(0, 20, Double.NaN, 0).tps());

        for (int i = 0; i < 30; i++) {
            metrics.tick(Double.NaN);
        }

        var reading = metrics.sample(1_000_000_000L, 15, Double.NaN, 0);
        assertEquals(15, reading.tps());
        assertNull(reading.mspt());
        assertNull(reading.cpuPercent());
    }
}
