package dev.cosmoworks.deepcore.web;

import com.google.gson.JsonParser;
import dev.cosmoworks.deepcore.model.Ore;
import dev.cosmoworks.deepcore.model.PlayerStats;
import dev.cosmoworks.deepcore.model.Snapshot;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class WebTest {

    private static final PlayerStats PLAYER = new PlayerStats(UUID.randomUUID(), "Miner_7", 20, 1, 1, Map.of(Ore.DIAMOND, 1L));

    @Test
    void servesDashboardAndSharesASnapshotAcrossVisitors() throws Exception {
        var calls = new AtomicInteger();

        try (var web = new Web("127.0.0.1", 0, () -> {
            calls.incrementAndGet();
            return new Snapshot(1, List.of(PLAYER), List.of(), 3, 0.75, 1, 3);
        }, name -> name.equalsIgnoreCase(PLAYER.name()) ? PLAYER : null)) {

            for (String page : List.of("/", "/app.js", "/style.css", "/mine.svg")) {
                var asset = get(web, page);
                assertEquals(200, asset.statusCode(), page);
                assertFalse(asset.body().isBlank());
                assertTrue(asset.headers().firstValue("Content-Security-Policy").isPresent());
            }

            var response = get(web, "/api/summary");
            assertEquals(200, response.statusCode());

            var summary = JsonParser.parseString(response.body()).getAsJsonObject();
            assertEquals("Miner_7", summary.getAsJsonArray("leaders").get(0).getAsJsonObject().get("name").getAsString());
            assertEquals(3, summary.get("queries").getAsLong());
            assertTrue(summary.has("server"));

            var server = summary.getAsJsonObject("server");
            assertTrue(server.get("heapMiB").getAsDouble() > 0);
            assertFalse(server.has("tps"));
            assertFalse(server.has("mspt"));
            assertEquals(response.body(), get(web, "/api/summary").body());
            assertEquals(1, calls.get());
            assertTrue(get(web, "/api/player?name=miner_7").body().contains("\"DIAMOND\":1"));
            assertEquals(404, get(web, "/api/player?name=Unknown").statusCode());
        }
    }

    @Test
    void servesPublicJoinInstructions() throws Exception {
        try (var web = new Web("127.0.0.1", 0, () -> fail("guide does not need a summary"),
                name -> fail("guide does not need a player lookup"))) {
            var response = get(web, "/");
            assertEquals(200, response.statusCode());
            var guide = response.body().split("<dialog id=\"guide\"", 2);
            assertEquals(2, guide.length);
            for (String text : List.of("26.4.1", "Multiplayer", "Direct Connection", "play.cosmoworks.dev",
                    "Join Server", "Up to 5 players", "/stats", "/upgrade", "/top", "/progress", "every 100 blocks")) {
                assertTrue(guide[1].contains(text), text);
            }
            assertFalse(guide[1].contains("localhost"));
        }
    }

    @Test
    void rejectsMalformedNamesAndUnknownAssetsAndHidesDatabaseErrors() throws Exception {
        try (var web = new Web("127.0.0.1", 0, () -> {
            throw new IllegalStateException("private details");
        }, name -> fail("invalid name reached the store"))) {
            for (String query : List.of("", "?name=", "?name=a&name=b", "?name=Miner%20B", "?name=12345678901234567")) {
                assertEquals(400, get(web, "/api/player" + query).statusCode());
            }

            assertEquals(404, get(web, "/other.js").statusCode());

            var error = get(web, "/api/summary");
            assertEquals(503, error.statusCode());
            assertFalse(error.body().contains("private details"));
        }
    }

    private HttpResponse<String> get(Web web, String path) throws IOException, InterruptedException {
        try (var client = HttpClient.newHttpClient()) {
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + web.port() + path)).build();
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }
}
