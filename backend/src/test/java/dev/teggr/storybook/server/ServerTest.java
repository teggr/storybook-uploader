package dev.teggr.storybook.server;

import static org.junit.jupiter.api.Assertions.*;
import com.codename1.backend.HttpServer;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerTest {
    @TempDir Path root;
    @Test void defaultsUploadLimitsAndRejectsIncompatibleOverrides() {
        assertEquals(Map.of("CN1_HTTP_MAX_SPOOLED_BODY_MB", "251", "CN1_HTTP_MAX_UPLOAD_MB", "251"),
                Server.uploadDefaults(Map.of()));
        assertEquals(Map.of("CN1_HTTP_MAX_UPLOAD_MB", "251"),
                Server.uploadDefaults(Map.of("CN1_HTTP_MAX_SPOOLED_BODY_MB", "300")));
        assertTrue(Server.uploadDefaults(Map.of("CN1_HTTP_MAX_SPOOLED_BODY_MB", "251",
                "CN1_HTTP_MAX_UPLOAD_MB", "300")).isEmpty());
        assertThrows(IllegalArgumentException.class,
                () -> Server.uploadDefaults(Map.of("CN1_HTTP_MAX_UPLOAD_MB", "64")));
        assertThrows(IllegalArgumentException.class,
                () -> Server.uploadDefaults(Map.of("CN1_HTTP_MAX_SPOOLED_BODY_MB", "invalid")));
    }
    @Test void requiresSameOriginHostAndMutationToken() throws Exception {
        try (Server server = new Server(root, root.resolve("web"), 8080, new MediaTools(), new TonieService())) {
            assertEquals(403, server.handle(request("GET", "/api/config", Map.of("Host", "evil.example"))).getStatus());
            assertEquals(403, server.handle(request("GET", "/api/config", Map.of("Host", "localhost:8080", "Origin", "https://evil.example"))).getStatus());
            assertEquals(403, server.handle(request("POST", "/api/jobs", Map.of("Host", "localhost:8080"))).getStatus());
            assertNotEquals(403, server.handle(request("GET", "/", Map.of("Host", "localhost:8080",
                    "Sec-Fetch-Site", "cross-site", "Sec-Fetch-Mode", "navigate", "Sec-Fetch-Dest", "document"))).getStatus());
            assertEquals(403, server.handle(request("GET", "/api/config", Map.of("Host", "localhost:8080",
                    "Sec-Fetch-Site", "cross-site", "Sec-Fetch-Mode", "navigate", "Sec-Fetch-Dest", "document"))).getStatus());
            var config = server.handle(request("GET", "/api/config", Map.of("Host", "localhost:8080")));
            assertEquals(200, config.getStatus());
            String token = Json.text(Json.object(new String(config.getBody(), java.nio.charset.StandardCharsets.UTF_8)), "token");
            var headers = Map.of("Host", "localhost:8080", "X-Storybook-Token", token, "Content-Type", "application/json");
            var saved = server.handle(HttpServer.Request.of("POST", "/api/credentials", headers,
                    "{\"username\":\"person\",\"password\":\"secret\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            assertEquals(200, saved.getStatus());
            assertFalse(new String(saved.getBody(), java.nio.charset.StandardCharsets.UTF_8).contains("secret"));
            config = server.handle(request("GET", "/api/config", Map.of("Host", "localhost:8080")));
            String configBody = new String(config.getBody(), java.nio.charset.StandardCharsets.UTF_8);
            assertEquals(Boolean.TRUE, Json.object(configBody).get("credentialsConfigured"));
            assertFalse(configBody.contains("secret"));
            var invalid = server.handle(request("POST", "/api/jobs",
                    Map.of("Host", "localhost:8080", "X-Storybook-Token", token, "Content-Type", "application/json")));
            assertEquals(400, invalid.getStatus());
            assertEquals(400, server.handle(post("/api/credentials", headers, "{")).getStatus());
            assertEquals(200, server.handle(request("GET", "/api/library", Map.of("Host", "localhost:8080"))).getStatus());
        }
    }
    @Test void upstreamJsonFailureIsNotReportedAsMalformedClientRequest() throws Exception {
        TonieService tonies = new TonieService() {
            @Override List<Map<String, Object>> list() throws Exception {
                throw new com.fasterxml.jackson.core.JsonParseException(null, "upstream response");
            }
        };
        try (Server server = new Server(root, root.resolve("web"), 8080, new MediaTools(), tonies)) {
            var response = server.handle(request("GET", "/api/tonies", Map.of("Host", "localhost:8080")));
            assertEquals(502, response.getStatus());
            String body = new String(response.getBody(), java.nio.charset.StandardCharsets.UTF_8);
            assertFalse(body.contains("Malformed JSON request"));
            assertFalse(body.contains("upstream response"));
        }
    }
    @Test void exposesSortedLibraryMetadataAndLocalArtwork() throws Exception {
        String id;
        byte[] artwork = {1, 2, 3};
        try (Library lib = new Library(root)) {
            var z = lib.publish(Files.writeString(lib.staging.resolve("z.mp3"), "z"), "Zebra", 30, "import");
            var a = lib.publish(Files.writeString(lib.staging.resolve("a.mp3"), "a"), "Apple", 20, "youtube", "Creator");
            id = a.id();
            lib.saveArtwork(id, artwork);
            assertNotEquals(z.id(), id);
        }
        try (Server server = new Server(root, root.resolve("web"), 8080, new MediaTools(), new TonieService())) {
            var headers = Map.of("Host", "localhost:8080");
            var response = server.handle(request("GET", "/api/library?sort=title", headers));
            assertEquals(200, response.getStatus());
            var items = (List<?>) Json.object(new String(response.getBody(), java.nio.charset.StandardCharsets.UTF_8)).get("items");
            var first = (Map<?, ?>) items.get(0);
            assertEquals("Apple", first.get("title"));
            assertEquals("Creator", first.get("creator"));
            assertEquals("/api/artwork/" + id, first.get("artwork"));
            var image = server.handle(request("GET", "/api/artwork/" + id, headers));
            assertEquals(200, image.getStatus());
            assertArrayEquals(artwork, image.getBody());
            assertEquals(404, server.handle(request("GET", "/api/artwork/" + UUID.randomUUID(), headers)).getStatus());
        }
    }
    @Test void preventsAccountAndChapterChangesDuringJob() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        MediaTools media = new MediaTools() {
            @Override Preview preview(String url) { return new Preview("abcdefghijk", url, "Video", "Author", 30); }
        };
        TonieService tonies = new TonieService() {
            @Override Map<String, Object> destination(String key) throws Exception {
                entered.countDown();
                release.await(5, TimeUnit.SECONDS);
                throw new Problem(409, "Test ended");
            }
        };
        try (Server server = new Server(root, root.resolve("web"), 8080, media, tonies)) {
            var config = server.handle(request("GET", "/api/config", Map.of("Host", "localhost:8080")));
            String token = Json.text(Json.object(new String(config.getBody(), java.nio.charset.StandardCharsets.UTF_8)), "token");
            var headers = Map.of("Host", "localhost:8080", "X-Storybook-Token", token, "Content-Type", "application/json");
            String job = "{\"url\":\"https://youtu.be/abcdefghijk\",\"title\":\"Video\",\"tonie\":\"test\",\"revision\":\"r\",\"position\":0}";
            assertEquals(202, server.handle(post("/api/jobs", headers, job)).getStatus());
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertEquals(409, server.handle(post("/api/credentials", headers, "{\"username\":\"new\",\"password\":\"secret\"}")).getStatus());
            assertEquals(409, server.handle(post("/api/tonies/delete-chapter", headers, "{\"tonie\":\"test\",\"revision\":\"r\",\"position\":0}")).getStatus());
            release.countDown();
        } finally { release.countDown(); }
    }
    private static HttpServer.Request post(String path, Map<String, String> headers, String body) {
        return HttpServer.Request.of("POST", path, headers, body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    private static HttpServer.Request request(String method, String path, Map<String, String> headers) {
        return HttpServer.Request.of(method, path, headers, "{}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
