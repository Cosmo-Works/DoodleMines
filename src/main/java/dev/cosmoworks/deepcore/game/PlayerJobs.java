package dev.cosmoworks.deepcore.game;

import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class PlayerJobs implements AutoCloseable {

    static final int CAPACITY = 32;
    private final ExecutorService[] queues = { queue(), queue() };

    private static ExecutorService queue() {
        return new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(CAPACITY), Thread.ofPlatform().name("miner-db-", 0).daemon().factory());
    }

    ExecutorService forPlayer(UUID id) {
        return queues[Math.floorMod(id.hashCode(), queues.length)];
    }

    @Override
    public void close() {
        for (var queue : queues) queue.shutdown();
        for (var queue : queues) queue.close();
    }
}
