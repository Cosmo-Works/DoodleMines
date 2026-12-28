package dev.cosmoworks.deepcore.game;

import dev.cosmoworks.deepcore.model.Ore;
import dev.cosmoworks.deepcore.model.PlayerStats;
import dev.cosmoworks.deepcore.persistence.Store;
import net.minestom.server.MinecraftServer;
import net.minestom.server.command.builder.Command;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.event.inventory.InventoryPreClickEvent;
import net.minestom.server.event.item.ItemDropEvent;
import net.minestom.server.event.player.AsyncPlayerConfigurationEvent;
import net.minestom.server.event.player.PlayerBlockBreakEvent;
import net.minestom.server.event.player.PlayerBlockPlaceEvent;
import net.minestom.server.event.player.PlayerCancelDiggingEvent;
import net.minestom.server.event.player.PlayerDisconnectEvent;
import net.minestom.server.event.player.PlayerSpawnEvent;
import net.minestom.server.event.player.PlayerStartDiggingEvent;
import net.minestom.server.event.player.PlayerSwapItemEvent;
import net.minestom.server.event.server.ServerListPingEvent;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.WorldBorder;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.timer.TaskSchedule;
import net.minestom.server.utils.block.BlockBreakCalculation;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Function;
import java.util.stream.Collectors;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.AQUA;
import static net.kyori.adventure.text.format.NamedTextColor.GOLD;
import static net.kyori.adventure.text.format.NamedTextColor.RED;

public final class MiningGame {

    private final Store store;
    private final PlayerJobs jobs;
    private final Quarry quarry = new Quarry();
    private final PlayerSlots slots = new PlayerSlots();
    private final Map<Player, Quarry.Dig> digging = new ConcurrentHashMap<>();
    private final InstanceContainer world = MinecraftServer.getInstanceManager().createInstanceContainer();

    public MiningGame(Store store, PlayerJobs jobs) {
        this.store = store;
        this.jobs = jobs;
    }

    public void install() {
        world.setGenerator(quarry::generate);
        world.setWorldBorder(new WorldBorder(31, 0.5, 0.5, 0, 0));
        world.setTime(6000);
        var events = MinecraftServer.getGlobalEventHandler();
        events.addListener(AsyncPlayerConfigurationEvent.class, this::join);
        events.addListener(PlayerSpawnEvent.class, this::spawn);
        events.addListener(PlayerStartDiggingEvent.class, this::startDig);
        events.addListener(PlayerBlockBreakEvent.class, this::finishDig);
        events.addListener(PlayerCancelDiggingEvent.class, event -> digging.remove(event.getPlayer()));
        events.addListener(PlayerDisconnectEvent.class, event -> {
            slots.release(event.getPlayer());
            digging.remove(event.getPlayer());
        });
        events.addListener(ServerListPingEvent.class, slots::advertise);
        events.addListener(PlayerBlockPlaceEvent.class, event -> event.setCancelled(true));
        events.addListener(ItemDropEvent.class, event -> event.setCancelled(true));
        events.addListener(PlayerSwapItemEvent.class, event -> event.setCancelled(true));
        events.addListener(InventoryPreClickEvent.class, event -> event.setCancelled(true));

        command("stats", player -> stats(store.find(player.getUsername())));
        command("upgrade", player -> stats(store.upgrade(player.getUuid())));
        command("top", _ -> store.snapshot().leaders().stream().map(p -> p.name() + " " + p.mined()).collect(Collectors.joining("  •  ", "Top miners  ", "")));
        command("progress", _ -> {
            long total = store.snapshot().mined();
            return "Community  •  " + total + " mined  •  " + total / 100 + " milestones  •  " + (100 - total % 100) + " to the next";
        });
    }

    private void join(AsyncPlayerConfigurationEvent event) {
        var player = event.getPlayer();
        if (!slots.reserve(player)) {
            if (player.isOnline()) {
                player.kick(text("Could not join Doodle Mines. The server may be full (" + PlayerSlots.LIMIT
                        + " players), or your account may already be connected. Please try again."));
            }
            return;
        }

        var id = player.getUuid();
        String name = player.getUsername();
        boolean configured = false;
        try {
            jobs.forPlayer(id).submit(() -> store.join(id, name)).get();
            event.setSpawningInstance(world);
            player.setRespawnPoint(new Pos(0.5, 65, 0.5, 0, 32));
            configured = true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            player.kick(text("Server stopping."));
        } catch (ExecutionException | RejectedExecutionException e) {
            player.kick(text("Could not load your miner. Please reconnect."));
        } finally {
            if (!configured) slots.release(player);
        }
    }

    private void spawn(PlayerSpawnEvent event) {
        var player = event.getPlayer();
        player.setInvulnerable(true);
        player.getInventory().setItemStack(0, ItemStack.of(Material.IRON_PICKAXE).withCustomName(text("Doodle Mines pickaxe", AQUA)));
        player.setHeldItemSlot((byte) 0);
        player.sendMessage(text("Doodle Mines  •  Mine the ore floor. Your pickaxe level multiplies coins.", AQUA));
        player.sendMessage(text("/stats   /upgrade   /top   /progress", GOLD));
    }

    private static boolean canMine(Player player, BlockVec cell) {
        return player.getItemInMainHand().material() == Material.IRON_PICKAXE
                && player.getPosition().add(0, player.getEyeHeight(), 0).distanceSquared(cell.x() + 0.5, cell.y() + 0.5, cell.z() + 0.5) <= 25;
    }

    private void startDig(PlayerStartDiggingEvent event) {
        var player = event.getPlayer();
        var cell = event.getBlockPosition();
        var ore = Quarry.oreAt(cell);
        digging.remove(player);
        if (ore == null || !event.getBlock().compare(Quarry.block(ore)) || !canMine(player, cell)) {
            event.setCancelled(true);
            return;
        }
        int ticks = BlockBreakCalculation.breakTicks(event.getBlock(), player);
        digging.put(player, new Quarry.Dig(cell, player.getAliveTicks(), ticks));
    }

    private void finishDig(PlayerBlockBreakEvent event) {
        event.setCancelled(true);
        var player = event.getPlayer();
        var cell = event.getBlockPosition();
        var dig = digging.remove(player);
        var ore = Quarry.oreAt(cell);
        if (dig == null || !dig.ready(cell, player.getAliveTicks()) || ore == null || !canMine(player, cell)
                || !event.getBlock().compare(Quarry.block(ore)) || !quarry.claim(cell)) {
            return;
        }
        if (!submit(player, () -> {
            var stats = store.mine(player.getUuid(), ore);
            var reward = text("+" + ore.value() * stats.level() + " coins  •  " + ore + "  •  " + stats.coins() + " total", GOLD);
            player.scheduler().scheduleNextTick(() -> player.sendActionBar(reward));
        })) {
            quarry.release(cell);
            return;
        }
        event.setResultBlock(Block.SMOOTH_BASALT);
        event.setCancelled(false);
        world.scheduler().buildTask(() -> {
            quarry.release(cell);
            if (world.isChunkLoaded(cell)) world.setBlock(cell, Quarry.block(ore));
        }).delay(TaskSchedule.seconds(10)).schedule();
    }

    private static String stats(PlayerStats stats) {
        String next = stats.upgradeCost() == 0 ? "Max level" : "Next upgrade " + stats.upgradeCost() + " coins";
        return "Pickaxe L" + stats.level() + "  •  " + stats.coins() + " coins  •  " + next + "\n" + stats.mined() + " mined  •  " + stats.inventory();
    }

    private void command(String name, Function<Player, String> action) {
        var command = new Command(name);
        command.setDefaultExecutor((sender, _) -> {
            if (sender instanceof Player player) {
                submit(player, () -> {
                    var message = text(action.apply(player), AQUA);
                    player.scheduler().scheduleNextTick(() -> player.sendMessage(message));
                });
            }
        });
        MinecraftServer.getCommandManager().register(command);
    }

    private boolean submit(Player player, Runnable job) {
        try {
            jobs.forPlayer(player.getUuid()).execute(() -> {
                try {
                    job.run();
                } catch (RuntimeException e) {
                    player.scheduler().scheduleNextTick(() -> player.sendMessage(text("Could not confirm your change. Check /stats.", RED)));
                }
            });
            return true;
        } catch (RejectedExecutionException e) {
            player.sendActionBar(text("Mine is busy. Please try again.", RED));
            return false;
        }
    }
}
