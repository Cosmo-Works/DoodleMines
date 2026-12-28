package dev.cosmoworks.deepcore.game;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerJobsTest {

    @Test
    void queuesInOrderBoundsWorkAndDrainsAtShutdown() throws InterruptedException {

        var jobs = new PlayerJobs();
        var player = UUID.randomUUID();
        var ready = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var order = new ArrayList<Integer>();

        try (jobs) {
            var queue = jobs.forPlayer(player);
            queue.submit(() -> {
                ready.countDown();
                return release.await(5, TimeUnit.SECONDS);
            });

            try {
                assertTrue(ready.await(5, TimeUnit.SECONDS));
                for (int i = 0; i < PlayerJobs.CAPACITY; i++) {
                    int index = i;
                    jobs.forPlayer(player).execute(() -> order.add(index));
                }
                assertThrows(RejectedExecutionException.class, () -> queue.execute(() -> order.add(-1)));
                assertTrue(order.isEmpty());
            } finally {
                release.countDown();
            }
        }

        assertEquals(IntStream.range(0, PlayerJobs.CAPACITY).boxed().toList(), order);
        assertThrows(RejectedExecutionException.class, () -> jobs.forPlayer(player).execute(order::clear));
    }
}
