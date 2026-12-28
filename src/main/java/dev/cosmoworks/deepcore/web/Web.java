package dev.cosmoworks.deepcore.web;

import com.google.gson.Gson;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.cosmoworks.deepcore.model.PlayerStats;
import dev.cosmoworks.deepcore.model.Snapshot;
import dev.cosmoworks.deepcore.persistence.Store;
import net.minestom.server.MinecraftServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;

public final class Web implements AutoCloseable {

    private static final Gson JSON = new Gson();
    private static final Map<String, String> ASSETS = Map.of(
            "/index.html", "text/html; charset=utf-8",
            "/app.js", "text/javascript; charset=utf-8",
            "/style.css", "text/css; charset=utf-8",
            "/mine.svg", "image/svg+xml"
    );

    private final HttpServer server;
    private final ServerMetrics metrics = new ServerMetrics(System.nanoTime());
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(4, 4, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(32), new ThreadPoolExecutor.CallerRunsPolicy());
    private final Supplier<Snapshot> snapshot;
    private final Function<String, PlayerStats> player;
    private String summary;
    private long refreshed;

    public Web(Store store, String host, int port) throws IOException {
        this(host, port, store::snapshot, store::find);
        metrics.start(MinecraftServer.getGlobalEventHandler());
    }

    Web(String host, int port, Supplier<Snapshot> snapshot, Function<String, PlayerStats> player) throws IOException {
        this.snapshot = snapshot;
        this.player = player;
        server = HttpServer.create(new InetSocketAddress(host, port), 32);
        server.createContext("/", this::handle);
        server.setExecutor(workers);
        server.start();
    }

    int port() {
        return server.getAddress().getPort();
    }

    private synchronized String summary() {
        if (summary == null || System.nanoTime() - refreshed > Duration.ofSeconds(4).toNanos()) {
            var data = JSON.toJsonTree(snapshot.get()).getAsJsonObject();
            data.add("server", JSON.toJsonTree(metrics.latest()));
            summary = JSON.toJson(data);
            refreshed = System.nanoTime();
        }

        return summary;
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            var headers = exchange.getResponseHeaders();
            headers.set("Content-Security-Policy", "default-src 'self'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'none'");
            headers.set("X-Content-Type-Options", "nosniff");
            headers.set("Cache-Control", "no-store");

            if (!exchange.getRequestMethod().equals("GET")) {
                headers.set("Allow", "GET");
                reply(exchange, 405, "GET only");
                return;
            }

            var uri = exchange.getRequestURI();
            String path = uri.getRawPath();

            try {
                switch (path) {
                    case "/api/summary" -> reply(exchange, 200, summary());
                    case "/api/player" -> {
                        String query = uri.getRawQuery();
                        if (query == null || !query.matches("name=[a-zA-Z0-9_]{1,16}")) {
                            reply(exchange, 400, "Invalid player name");
                            return;
                        }
                        var result = player.apply(query.substring(5));
                        if (result == null) {
                            reply(exchange, 404, "Player not found");
                        } else {
                            reply(exchange, 200, JSON.toJson(result));
                        }
                    }
                    default -> asset(exchange, path.equals("/") ? "/index.html" : path);
                }
            } catch (RuntimeException unavailable) {
                reply(exchange, 503, "Temporarily unavailable");
            }
        }
    }

    private void asset(HttpExchange exchange, String path) throws IOException {

        if (!ASSETS.containsKey(path)) {
            reply(exchange, 404, "Not found");
            return;
        }

        try (var stream = Web.class.getResourceAsStream("/web" + path)) {
            if (stream == null) {
                reply(exchange, 404, "Not found");
                return;
            }

            exchange.getResponseHeaders().set("Content-Type", ASSETS.get(path));
            exchange.sendResponseHeaders(200, 0);
            stream.transferTo(exchange.getResponseBody());
        }
    }

    private void reply(HttpExchange exchange, int status, String body) throws IOException {
        var bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", status == 200 ? "application/json" : "text/plain");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    @Override
    public void close() {
        server.stop(0);
        metrics.close();
        workers.shutdownNow();
    }
}
