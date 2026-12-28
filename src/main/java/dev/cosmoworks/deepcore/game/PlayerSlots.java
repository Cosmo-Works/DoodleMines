package dev.cosmoworks.deepcore.game;

import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;
import net.minestom.server.event.server.ServerListPingEvent;
import net.minestom.server.ping.Status;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.GRAY;
import static net.kyori.adventure.text.format.NamedTextColor.WHITE;
import static net.kyori.adventure.text.format.TextDecoration.BOLD;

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
        var description = text()
                .append(text("Doodle Mines", WHITE, BOLD))
                .append(text("  •  Java " + MinecraftServer.VERSION_NAME
                        + "\nMine ore, earn coins and upgrade your pickaxe.", GRAY))
                .build();
        event.setStatus(Status.builder(status).description(description).playerInfo(players).build());
    }
}
