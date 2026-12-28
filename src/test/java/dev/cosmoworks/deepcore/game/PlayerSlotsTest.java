package dev.cosmoworks.deepcore.game;

import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.minestom.server.Auth;
import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;
import net.minestom.server.event.server.ServerListPingEvent;
import net.minestom.server.network.packet.server.SendablePacket;
import net.minestom.server.network.player.GameProfile;
import net.minestom.server.network.player.PlayerConnection;
import net.minestom.server.ping.ServerListPingType;
import net.minestom.server.ping.Status;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class PlayerSlotsTest {

    @BeforeAll
    static void startMinestom() {
        MinecraftServer.init(new Auth.Offline());
    }

    @AfterAll
    static void stopMinestom() {
        MinecraftServer.stopCleanly();
    }

    @Test
    void rejectsSixthPlayerAndReusesReleasedSlot() {
        var slots = new PlayerSlots();
        var players = IntStream.range(0, 6).mapToObj(_ -> player(UUID.randomUUID())).toList();
        players.subList(0, 5).forEach(player -> assertTrue(slots.reserve(player)));
        assertFalse(slots.reserve(players.get(5)));

        slots.release(players.getFirst());
        assertTrue(slots.reserve(players.get(5)));
        assertFalse(slots.reserve(player(UUID.randomUUID())));
    }

    @Test
    void staleDisconnectCannotReleaseAnotherConnectionForTheSamePlayer() {
        var slots = new PlayerSlots();
        var id = UUID.randomUUID();
        var first = player(id);
        var replacement = player(id);
        assertTrue(slots.reserve(first));
        assertFalse(slots.reserve(replacement));
        slots.release(first);
        assertTrue(slots.reserve(replacement));
        assertTrue(slots.reserve(replacement));
        slots.release(first);
        IntStream.range(0, 4).forEach(_ -> assertTrue(slots.reserve(player(UUID.randomUUID()))));
        assertFalse(slots.reserve(player(UUID.randomUUID())));
    }

    @Test
    void disconnectedPlayerCannotReserveEvenIfConfigurationArrivesLate() {
        var slots = new PlayerSlots();
        var player = player(UUID.randomUUID());
        player.getPlayerConnection().disconnect();
        slots.release(player);
        assertFalse(slots.reserve(player));
    }

    @Test
    void reclaimsOfflineSlotWithoutWaitingForDisconnectEvent() {
        var slots = new PlayerSlots();
        var players = IntStream.range(0, 5).mapToObj(_ -> player(UUID.randomUUID())).toList();
        players.forEach(player -> assertTrue(slots.reserve(player)));
        var departed = players.getFirst();
        departed.getPlayerConnection().disconnect();

        var replacement = player(departed.getUuid());
        assertTrue(slots.reserve(replacement));
        slots.release(departed);
        assertFalse(slots.reserve(player(UUID.randomUUID())));
    }

    @Test
    void allowsOnlyFiveConcurrentAdmissions() throws Exception {
        var slots = new PlayerSlots();
        var players = IntStream.range(0, 20).mapToObj(_ -> player(UUID.randomUUID())).toList();
        var ready = new CountDownLatch(players.size());
        var start = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var results = new ArrayList<Future<Boolean>>();
            for (var player : players) {
                results.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return slots.reserve(player);
                }));
            }
            boolean allReady = ready.await(5, TimeUnit.SECONDS);
            start.countDown();
            assertTrue(allReady);
            int admitted = 0;
            for (var result : results) {
                if (result.get(5, TimeUnit.SECONDS)) admitted++;
            }
            assertEquals(5, admitted);
        }
    }

    @Test
    void advertisesMotdAndFiveSlotsWithoutCountingReservationsAsOnline() {
        var slots = new PlayerSlots();
        assertTrue(slots.reserve(player(UUID.randomUUID())));

        var event = new ServerListPingEvent(ServerListPingType.MODERN_FULL_RGB);
        event.setStatus(Status.builder(event.getStatus()).playerInfo(3, 4).build());
        slots.advertise(event);

        assertEquals(3, event.getStatus().playerInfo().onlinePlayers());
        assertEquals(5, event.getStatus().playerInfo().maxPlayers());
        assertEquals("Doodle Mines  •  Java 26.4.1\nMine ore, earn coins and upgrade your pickaxe.",
                PlainTextComponentSerializer.plainText().serialize(event.getStatus().description()));
    }

    private static Player player(UUID id) {
        return new Player(new PlayerConnection() {
            @Override
            public void sendPacket(SendablePacket packet) {
            }

            @Override
            public SocketAddress getRemoteAddress() {
                return new InetSocketAddress(0);
            }
        }, new GameProfile(id, "Miner"));
    }
}
