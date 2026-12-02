package dev.teggr.storybook.server;

import static org.junit.jupiter.api.Assertions.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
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
    @Test void defaultsUploadLimitsAndRejectsIncompatibleOverrides() throws Exception {
        assertEquals(251L * 1024 * 1024, new AppSettings(new MockEnvironment()).maxRequestBytes);
        assertEquals(300L * 1024 * 1024, new AppSettings(new MockEnvironment()
                .withProperty("CN1_HTTP_MAX_UPLOAD_MB", "300")).maxRequestBytes);
        assertThrows(IllegalArgumentException.class,
                () -> new AppSettings(new MockEnvironment().withProperty("CN1_HTTP_MAX_UPLOAD_MB", "64")));
        assertThrows(IllegalArgumentException.class,
                () -> new AppSettings(new MockEnvironment().withProperty("CN1_HTTP_MAX_SPOOLED_BODY_MB", "invalid")));
    }
    @Test void springConfigurationOverridesLegacyAliasesWithoutChangingDefaultStorage() throws Exception {
        var settings = new AppSettings(new MockEnvironment().withProperty("PORT", "18080")
                .withProperty("server.port", "18081").withProperty("CN1_WEBAPP_ROOT", root.toString())
                .withProperty("STORYBOOK_DATA", root.resolve("library").toString()));
        assertEquals(18081, settings.port);
        assertEquals(root.toAbsolutePath(), settings.web);
        assertEquals(root.resolve("library").toAbsolutePath(), settings.data);
        assertEquals(Path.of("data").toAbsolutePath(), new AppSettings(new MockEnvironment()).data);
    }
    @Test void allowedHostsAreExactNormalizedHostNames() throws Exception {
        assertEquals(Set.of(), new AppSettings(new MockEnvironment()).allowedHosts);
        assertEquals(Set.of("xps-homelab", "media.lan:8443"), new AppSettings(new MockEnvironment()
                .withProperty("STORYBOOK_ALLOWED_HOSTS", " XPS-Homelab , media.lan:8443,")).allowedHosts);
        for (String invalid : new String[] {"*", "evil.example/path", "http://xps-homelab", "-bad"})
            assertThrows(IllegalArgumentException.class, () -> new AppSettings(new MockEnvironment()
                    .withProperty("STORYBOOK_ALLOWED_HOSTS", invalid)), invalid);
    }
    @Test void authConfigurationFailsClosed() {
        assertThrows(IllegalStateException.class, () -> new AuthSettings(new MockEnvironment()));
        var env = new MockEnvironment();
        TestAuth.PROPERTIES.forEach((key, value) -> env.setProperty(key, value.toString()));
        assertEquals("https://tenant.example/", new AuthSettings(env).issuer);
        env.setProperty("AUTH0_ALLOWED_SUBJECTS", " , ");
        assertThrows(IllegalStateException.class, () -> new AuthSettings(env));
        env.setProperty("AUTH0_ALLOWED_SUBJECTS", "auth0|allowed");
        env.setProperty("AUTH0_AUDIENCE", "client-id");
        assertThrows(IllegalStateException.class, () -> new AuthSettings(env));
        env.setProperty("AUTH0_AUDIENCE", "api");
        env.setProperty("AUTH0_ISSUER", "https://other.example/");
        assertThrows(IllegalStateException.class, () -> new AuthSettings(env));
        for (String origin : new String[] {"https://example/path", "https://user@example", "https://example/", "https://example?x=1"}) {
            assertThrows(IllegalArgumentException.class, () -> AppSettings.appOrigin(origin));
        }
    }
    @Test void browserFixtureServesOfflineAuthWithCryptographicallyValidToken() throws Exception {
        Files.createDirectories(root.resolve("web"));
        Files.writeString(root.resolve("web/index.html"), "fixture");
        try (FixtureServer server = new FixtureServer(root, root.resolve("web"), 8080, new MediaTools(), new TonieService())) {
            var headers = Map.of("Host", "localhost:8080");
            var sdk = server.handle(request("GET", "/auth0-spa-js.production.js", headers));
            assertEquals(200, sdk.getStatus());
            assertTrue(new String(sdk.getBody(), java.nio.charset.StandardCharsets.UTF_8).contains("/fixture-token"));
            var token = server.handle(request("GET", "/fixture-token", headers));
            assertEquals(200, token.getStatus());
            var env = new MockEnvironment();
            TestAuth.PROPERTIES.forEach((key, value) -> env.setProperty(key, value.toString()));
            var decoder = new TestAuth.Configuration().testJwtDecoder(new AuthSettings(env));
            assertEquals(TestAuth.SUBJECT, decoder.decode(new String(token.getBody(), java.nio.charset.StandardCharsets.UTF_8)).getSubject());
        }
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
            var saved = server.handle(FixtureServer.Request.of("POST", "/api/credentials", headers,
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
        assertThrows(IllegalStateException.class, () -> new AppSettings(new MockEnvironment()
                .withProperty("cn1.server.address", "0.0.0.0")));
    }
    @Test void containerBindingRetainsLocalRequestProtection() throws Exception {
        var properties = new MockEnvironment().withProperty("cn1.server.address", "0.0.0.0")
                .withProperty("storybook.container", "true");
        LocalSecurity security = new LocalSecurity(new AppSettings(properties));
        assertDoesNotThrow(() -> security.checkOrigin(servletRequest("GET", "/api/config", Map.of("Host", "localhost:8080"))));
        assertEquals(403, assertThrows(Problem.class, () -> security.checkOrigin(
                servletRequest("GET", "/api/config", Map.of("Host", "192.168.1.10:8080")))).status);
        assertEquals(403, assertThrows(Problem.class, () -> security.checkOrigin(
                servletRequest("GET", "/api/config", Map.of("Host", "localhost:8080", "Origin", "https://evil.example")))).status);
        assertEquals(403, assertThrows(Problem.class, () -> security.checkToken(
                servletRequest("POST", "/api/jobs", Map.of("Host", "localhost:8080")))).status);
        properties.setProperty("cn1.server.address", "192.168.1.10");
        assertThrows(IllegalStateException.class, () -> new AppSettings(properties));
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
            HttpRequest range = HttpRequest.newBuilder(audio).header("Authorization", "Bearer " + TestAuth.token()).header("Range", "bytes=1-3").GET().build();
            HttpResponse<byte[]> response = client.send(range, HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(206, response.statusCode());
            assertEquals("bytes 1-3/6", response.headers().firstValue("Content-Range").orElseThrow());
            assertArrayEquals("bcd".getBytes(java.nio.charset.StandardCharsets.UTF_8), response.body());
            HttpRequest head = HttpRequest.newBuilder(audio).header("Authorization", "Bearer " + TestAuth.token()).header("Range", "bytes=1-3")
                    .method("HEAD", HttpRequest.BodyPublishers.noBody()).build();
            response = client.send(head, HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(206, response.statusCode());
            assertEquals(0, response.body().length);
            response = client.send(HttpRequest.newBuilder(audio).header("Authorization", "Bearer " + TestAuth.token()).header("Range", "bytes=-2").GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertArrayEquals("ef".getBytes(java.nio.charset.StandardCharsets.UTF_8), response.body());
            response = client.send(HttpRequest.newBuilder(audio).header("Authorization", "Bearer " + TestAuth.token()).header("Range", "bytes=99-").GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(416, response.statusCode());
            assertEquals("bytes */6", response.headers().firstValue("Content-Range").orElseThrow());
            assertEquals("Invalid audio range.", new String(response.body(), java.nio.charset.StandardCharsets.UTF_8));
        }
    }
    @Test void realMultipartUploadsEnforceExactLimitAndChunkedJsonIsBounded() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) { port = socket.getLocalPort(); }
        Path data = root.resolve("library");
        MediaTools media = new MediaTools() {
            @Override double probe(Path file) { return 1; }
        };
        try (FixtureServer server = new FixtureServer(data, root.resolve("missing-web"), port, media, new TonieService())) {
            server.start();
            URI base = URI.create("http://127.0.0.1:" + port);
            HttpClient client = HttpClient.newHttpClient();
            var config = client.send(HttpRequest.newBuilder(base.resolve("/api/config"))
                            .header("Authorization", "Bearer " + TestAuth.token()).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            String token = Json.text(Json.object(config.body()), "token");
            Path file = root.resolve("limit.mp3");
            String boundary = "storybook-boundary";
            String prefix = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"Limit.mp3\"\r\n"
                    + "Content-Type: audio/mpeg\r\n\r\n";
            String suffix = "\r\n--" + boundary + "--\r\n";
            for (long size : new long[] {MediaTools.MAX_BYTES, MediaTools.MAX_BYTES + 1}) {
                try (var output = new java.io.RandomAccessFile(file.toFile(), "rw")) { output.setLength(size); }
                var body = HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString(prefix),
                        HttpRequest.BodyPublishers.ofFile(file), HttpRequest.BodyPublishers.ofString(suffix));
                var upload = HttpRequest.newBuilder(base.resolve("/api/library"))
                        .timeout(java.time.Duration.ofSeconds(60))
                        .header("Authorization", "Bearer " + TestAuth.token())
                        .header("X-Storybook-Token", token).header("Content-Type", "multipart/form-data; boundary=" + boundary)
                        .POST(body).build();
                var result = client.send(upload, HttpResponse.BodyHandlers.ofString());
                assertEquals(size == MediaTools.MAX_BYTES ? 201 : 413, result.statusCode(), result.body());
                if (size == MediaTools.MAX_BYTES)
                    assertEquals(size, ((Number) Json.object(result.body()).get("bytes")).longValue());
                else assertEquals("MP3 files must be at most 250 MiB.", Json.object(result.body()).get("error"));
            }
            byte[] oversized = ("{\"url\":\"" + "x".repeat(16_384) + "\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
            var chunked = HttpRequest.newBuilder(base.resolve("/api/preview")).header("X-Storybook-Token", token)
                    .header("Authorization", "Bearer " + TestAuth.token())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new java.io.ByteArrayInputStream(oversized))).build();
            var result = client.send(chunked, HttpResponse.BodyHandlers.ofString());
            assertEquals(413, result.statusCode());
            assertEquals("Request is too large.", Json.object(result.body()).get("error"));
            try (var entries = Files.list(data.resolve("staging"))) { assertEquals(0, entries.count()); }
        }
        try (Library reopened = new Library(data)) { assertEquals(1, reopened.list("").size()); }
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
    private static FixtureServer.Request post(String path, Map<String, String> headers, String body) {
        return FixtureServer.Request.of("POST", path, headers, body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    private static FixtureServer.Request request(String method, String path, Map<String, String> headers) {
        return FixtureServer.Request.of(method, path, headers, "{}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static MockHttpServletRequest servletRequest(String method, String path, Map<String, String> headers) {
        var request = new MockHttpServletRequest(method, path);
        headers.forEach(request::addHeader);
        return request;
    }
}
