package dev.cosmoworks.deepcore;

import dev.cosmoworks.deepcore.game.MiningGame;
import dev.cosmoworks.deepcore.game.PlayerJobs;
import dev.cosmoworks.deepcore.persistence.Store;
import dev.cosmoworks.deepcore.web.Web;
import net.minestom.server.Auth;
import net.minestom.server.MinecraftServer;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;

public final class DoodleMines {

    public static void main(String[] args) throws IOException {
        var env = System.getenv();
        var host = InetAddress.getByName(env.getOrDefault("MC_HOST", "127.0.0.1"));
        var address = new InetSocketAddress(host, Integer.parseInt(env.getOrDefault("MC_PORT", "25565")));
        var server = MinecraftServer.init(host.isLoopbackAddress() ? new Auth.Offline() : new Auth.Online());
        var shutdown = MinecraftServer.getSchedulerManager();

        try {
            var store = new Store();
            var jobs = new PlayerJobs();
            shutdown.buildShutdownTask(jobs::close);
            shutdown.buildShutdownTask(store::close);
            var web = new Web(store, env.getOrDefault("WEB_HOST", "127.0.0.1"), Integer.parseInt(env.getOrDefault("WEB_PORT", "8080")));
            shutdown.buildShutdownTask(web::close);
            new MiningGame(store, jobs).install();

            server.start(address);
        } catch (IOException | RuntimeException e) {
            MinecraftServer.stopCleanly();
            throw e;
        }
    }

}
