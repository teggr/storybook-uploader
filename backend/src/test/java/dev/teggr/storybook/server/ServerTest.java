package dev.teggr.storybook.server;

import static org.junit.jupiter.api.Assertions.*;
import com.codename1.backend.Config;
import com.codename1.backend.HttpServer;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerTest {
    @TempDir Path root;
    @Test void defaultsUploadLimitsAndRejectsIncompatibleOverrides() {
        assertEquals(Map.of("CN1_HTTP_MAX_SPOOLED_BODY_MB", "251", "CN1_HTTP_MAX_UPLOAD_MB", "251"),
                Launcher.uploadDefaults(Map.of()));
        assertEquals(Map.of("CN1_HTTP_MAX_UPLOAD_MB", "251"),
                Launcher.uploadDefaults(Map.of("CN1_HTTP_MAX_SPOOLED_BODY_MB", "300")));
        assertTrue(Launcher.uploadDefaults(Map.of("CN1_HTTP_MAX_SPOOLED_BODY_MB", "251",
                "CN1_HTTP_MAX_UPLOAD_MB", "300")).isEmpty());
        assertThrows(IllegalArgumentException.class,
                () -> Launcher.uploadDefaults(Map.of("CN1_HTTP_MAX_UPLOAD_MB", "64")));
        assertThrows(IllegalArgumentException.class,
                () -> Launcher.uploadDefaults(Map.of("CN1_HTTP_MAX_SPOOLED_BODY_MB", "invalid")));
    }
    @Test void requiresSameOriginHostAndMutationToken() throws Exception {
        try (FixtureServer server = new FixtureServer(root, root.resolve("web"), 8080, new MediaTools(), new TonieService())) {
            assertEquals(403, server.handle(request("GET", "/api/config", Map.of("Host", "evil.example"))).getStatus());
            assertEquals(403, server.handle(request("GET", "/api/config", Map.of("Host", "localhost:8080", "Origin", "https://evil.example"))).getStatus());
            assertEquals(403, server.handle(request("POST", "/api/jobs", Map.of("Host", "localhost:8080"))).getStatus());
            assertEquals(503, server.handle(request("GET", "/", Map.of("Host", "localhost:8080",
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
    @Test void refusesNonLoopbackBindAddresses() {
        Properties properties = new Properties();
        properties.setProperty("cn1.server.address", "0.0.0.0");
        assertThrows(IllegalStateException.class, () -> new LocalSecurity(Config.of(properties, "")));
    }
    @Test void containerBindingRetainsLocalRequestProtection() throws Exception {
        Properties properties = new Properties();
        properties.setProperty("cn1.server.address", "0.0.0.0");
        properties.setProperty("storybook.container", "true");
        LocalSecurity security = new LocalSecurity(Config.of(properties, ""));
        assertDoesNotThrow(() -> security.checkOrigin(request("GET", "/api/config", Map.of("Host", "localhost:8080"))));
        assertEquals(403, assertThrows(Problem.class, () -> security.checkOrigin(
                request("GET", "/api/config", Map.of("Host", "192.168.1.10:8080")))).status);
        assertEquals(403, assertThrows(Problem.class, () -> security.checkOrigin(
                request("GET", "/api/config", Map.of("Host", "localhost:8080", "Origin", "https://evil.example")))).status);
        assertEquals(403, assertThrows(Problem.class, () -> security.checkOrigin(
                request("POST", "/api/jobs", Map.of("Host", "localhost:8080")))).status);
        properties.setProperty("cn1.server.address", "192.168.1.10");
        assertThrows(IllegalStateException.class, () -> new LocalSecurity(Config.of(properties, "")));
    }
    @Test void streamsRangeBytesAndSupportsHeadOverHttp() throws Exception {
        String id;
        try (Library library = new Library(root)) {
            id = library.publish(Files.writeString(library.staging.resolve("audio.mp3"), "abcdef"),
                    "Story", 1, "import").id();
        }
        int port;
        try (ServerSocket socket = new ServerSocket(0)) { port = socket.getLocalPort(); }
        try (FixtureServer server = new FixtureServer(root, root.resolve("web"), port, new MediaTools(), new TonieService())) {
            server.start();
            HttpClient client = HttpClient.newHttpClient();
            URI audio = URI.create("http://127.0.0.1:" + port + "/api/audio/" + id);
            HttpRequest range = HttpRequest.newBuilder(audio).header("Range", "bytes=1-3").GET().build();
            HttpResponse<byte[]> response = client.send(range, HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(206, response.statusCode());
            assertEquals("bytes 1-3/6", response.headers().firstValue("Content-Range").orElseThrow());
            assertArrayEquals("bcd".getBytes(java.nio.charset.StandardCharsets.UTF_8), response.body());
            HttpRequest head = HttpRequest.newBuilder(audio).header("Range", "bytes=1-3")
                    .method("HEAD", HttpRequest.BodyPublishers.noBody()).build();
            response = client.send(head, HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(206, response.statusCode());
            assertEquals(0, response.body().length);
        }
    }
    @Test void bindsTypedPreviewRequest() throws Exception {
        MediaTools media = new MediaTools() {
            @Override Preview preview(String url) {
                assertEquals("https://youtu.be/abcdefghijk", url);
                return new Preview("abcdefghijk", url, "Video", "Author", 30);
            }
        };
        try (FixtureServer server = new FixtureServer(root, root.resolve("web"), 8080, media, new TonieService())) {
            var config = server.handle(request("GET", "/api/config", Map.of("Host", "localhost:8080")));
            String token = Json.text(Json.object(new String(config.getBody(), java.nio.charset.StandardCharsets.UTF_8)), "token");
            var headers = Map.of("Host", "localhost:8080", "X-Storybook-Token", token, "Content-Type", "application/json");
            var response = server.handle(post("/api/preview", headers, "{\"url\":\"https://youtu.be/abcdefghijk\"}"));
            assertEquals(200, response.getStatus());
            assertEquals("Video", Json.object(new String(response.getBody(), java.nio.charset.StandardCharsets.UTF_8)).get("title"));
        }
    }
    @Test void upstreamJsonFailureIsNotReportedAsMalformedClientRequest() throws Exception {
        TonieService tonies = new TonieService() {
            @Override List<Map<String, Object>> list() throws Exception {
                throw new com.fasterxml.jackson.core.JsonParseException(null, "upstream response");
            }
        };
        try (FixtureServer server = new FixtureServer(root, root.resolve("web"), 8080, new MediaTools(), tonies)) {
            var response = server.handle(request("GET", "/api/tonies", Map.of("Host", "localhost:8080")));
            assertEquals(502, response.getStatus());
            String body = new String(response.getBody(), java.nio.charset.StandardCharsets.UTF_8);
            assertFalse(body.contains("Malformed JSON request"));
            assertFalse(body.contains("upstream response"));
        }
    }
    @Test void databaseFailuresDoNotExposeSqlDetails() throws Exception {
        try (FixtureServer server = new FixtureServer(root, root.resolve("web"), 8080, new MediaTools(), new TonieService());
             var db = java.sql.DriverManager.getConnection("jdbc:sqlite:" + root.resolve("library.db"));
             var statement = db.createStatement()) {
            statement.execute("DROP TABLE audio");
            var response = server.handle(request("GET", "/api/library", Map.of("Host", "localhost:8080")));
            assertEquals(502, response.getStatus());
            String error = Json.text(Json.object(new String(response.getBody(), java.nio.charset.StandardCharsets.UTF_8)), "error");
            assertEquals("The backend could not complete this request. Check its log.", error);
        }
    }
    @Test void validatesPositionOnlyForUploadJobs() throws Exception {
        MediaTools media = new MediaTools() {
            @Override Preview preview(String url) throws java.io.IOException { throw new java.io.IOException("Test stopped"); }
        };
        int index = 0;
        for (String position : List.of("1.5", "\"unused\"", "{\"unused\":true}")) {
            try (FixtureServer server = new FixtureServer(root.resolve("library-" + index++), root.resolve("web"),
                    8080, media, new TonieService())) {
                var config = server.handle(request("GET", "/api/config", Map.of("Host", "localhost:8080")));
                String token = Json.text(Json.object(new String(config.getBody(), java.nio.charset.StandardCharsets.UTF_8)), "token");
                var headers = Map.of("Host", "localhost:8080", "X-Storybook-Token", token, "Content-Type", "application/json");
                var response = server.handle(post("/api/jobs", headers,
                        "{\"url\":\"https://youtu.be/abcdefghijk\",\"mode\":\"library\",\"title\":\"Video\",\"position\":" + position + "}"));
                assertEquals(202, response.getStatus(), position);
                assertEquals(0, Json.object(new String(response.getBody(), java.nio.charset.StandardCharsets.UTF_8)).get("position"));
            }
        }
        try (FixtureServer server = new FixtureServer(root.resolve("upload"), root.resolve("web"),
                8080, media, new TonieService())) {
            var config = server.handle(request("GET", "/api/config", Map.of("Host", "localhost:8080")));
            String token = Json.text(Json.object(new String(config.getBody(), java.nio.charset.StandardCharsets.UTF_8)), "token");
            var headers = Map.of("Host", "localhost:8080", "X-Storybook-Token", token, "Content-Type", "application/json");
            String job = "{\"url\":\"https://youtu.be/abcdefghijk\",\"title\":\"Video\",\"tonie\":\"test\",\"revision\":\"r\",\"position\":";
            var invalid = server.handle(post("/api/jobs", headers, job + "1.5}"));
            assertEquals(400, invalid.getStatus());
            assertEquals("position must be a whole number.",
                    Json.object(new String(invalid.getBody(), java.nio.charset.StandardCharsets.UTF_8)).get("error"));
            assertEquals(202, server.handle(post("/api/jobs", headers, job + "1.0}")).getStatus());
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
        try (FixtureServer server = new FixtureServer(root, root.resolve("web"), 8080, new MediaTools(), new TonieService())) {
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
        try (FixtureServer server = new FixtureServer(root, root.resolve("web"), 8080, media, tonies)) {
            var config = server.handle(request("GET", "/api/config", Map.of("Host", "localhost:8080")));
            String token = Json.text(Json.object(new String(config.getBody(), java.nio.charset.StandardCharsets.UTF_8)), "token");
            var headers = Map.of("Host", "localhost:8080", "X-Storybook-Token", token, "Content-Type", "application/json");
            String job = "{\"url\":\"https://youtu.be/abcdefghijk\",\"title\":\"Video\",\"tonie\":\"test\",\"revision\":\"r\",\"position\":0}";
            assertEquals(202, server.handle(post("/api/jobs", headers, job)).getStatus());
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertEquals(409, server.handle(post("/api/credentials", headers, "{\"username\":\"new\",\"password\":\"secret\"}")).getStatus());
            assertEquals(409, server.handle(post("/api/tonies/delete-chapter", headers, "{\"tonie\":\"test\",\"revision\":\"r\",\"position\":0}")).getStatus());
            assertEquals(409, server.handle(post("/api/credentials", headers, "{")).getStatus());
            assertEquals(409, server.handle(post("/api/tonies/delete-chapter", headers, "{")).getStatus());
            assertEquals(409, server.handle(post("/api/jobs", headers, "{\"mode\":123}")).getStatus());
            assertEquals(400, server.handle(post("/api/jobs", headers, "{")).getStatus());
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
