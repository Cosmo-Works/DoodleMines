package dev.cosmoworks.deepcore.web;

import com.sun.management.OperatingSystemMXBean;
import net.minestom.server.event.EventListener;
import net.minestom.server.event.GlobalEventHandler;
import net.minestom.server.event.server.ServerTickMonitorEvent;
import net.minestom.server.property.ServerProperties;

import java.lang.management.ManagementFactory;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

final class ServerMetrics implements AutoCloseable {

    record Reading(Double cpuPercent, double heapMiB, Double tps, Double mspt) { }

    private final ScheduledExecutorService sampler = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("server-metrics").factory());
    private final EventListener<ServerTickMonitorEvent> listener = EventListener.of(ServerTickMonitorEvent.class, event -> tick(event.getTickMonitor().getTickTime()));
    private GlobalEventHandler events;
    private volatile Reading latest = new Reading(null, heapBytes() / 1_048_576.0, null, null);
    private long started;
    private int ticks;
    private double tickMillis;

    ServerMetrics(long started) {
        this.started = started;
    }

    void start(GlobalEventHandler events) {
        var os = ManagementFactory.getOperatingSystemMXBean();

        if (os instanceof OperatingSystemMXBean bean) {
            bean.getProcessCpuLoad();
        }

        this.events = events;
        started = System.nanoTime();
        events.addListener(listener);
        sampler.scheduleWithFixedDelay(() -> {
            double load = os instanceof OperatingSystemMXBean bean ? bean.getProcessCpuLoad() : -1;
            long heap = heapBytes();
            latest = sample(System.nanoTime(), ServerProperties.SERVER_TICKS_PER_SECOND.get(), load, heap);
        }, 5, 5, TimeUnit.SECONDS);
    }

    Reading latest() {
        return latest;
    }

    synchronized void tick(double millis) {
        ticks++;
        tickMillis += millis >= 0 ? millis : Double.NaN;
    }

    synchronized Reading sample(long now, int target, double load, long bytes) {
        long elapsed = now - started;
        Double tps = elapsed > 0 ? Math.min(target, ticks * 1e9 / elapsed) : null;
        Double mspt = ticks > 0 && Double.isFinite(tickMillis) ? tickMillis / ticks : null;
        Double cpu = load >= 0 && load <= 1 ? load * 100 : null;
        started = now;
        ticks = 0;
        tickMillis = 0;

        return new Reading(cpu, bytes / 1_048_576.0, tps, mspt);
    }

    private static long heapBytes() {
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
    }

    @Override
    public void close() {
        if (events != null) {
            events.removeListener(listener);
        }
        sampler.shutdownNow();
    }
}
