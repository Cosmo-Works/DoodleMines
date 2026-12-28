package dev.cosmoworks.deepcore.game;

import net.minestom.server.entity.Player;
import net.minestom.server.event.server.ServerListPingEvent;
import net.minestom.server.ping.Status;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class PlayerSlots {

    static final int LIMIT = 5;

    private final Map<UUID, Player> reservations = new HashMap<>();

    synchronized boolean reserve(Player player) {
        if (!player.isOnline()) return false;
        // Minestom can skip the disconnect event if the player drops before their queued spawn.
        reservations.values().removeIf(reserved -> !reserved.isOnline());
        var id = player.getUuid();
        var current = reservations.get(id);
        if (current != null) return current == player;
        if (reservations.size() >= LIMIT) return false;
        reservations.put(id, player);
        return true;
    }

    synchronized void release(Player player) {
        var id = player.getUuid();
        if (reservations.get(id) == player) reservations.remove(id);
    }

    void advertise(ServerListPingEvent event) {
        var status = event.getStatus();
        var players = Status.PlayerInfo.builder(status.playerInfo()).maxPlayers(LIMIT).build();
        event.setStatus(Status.builder(status).playerInfo(players).build());
    }
}
