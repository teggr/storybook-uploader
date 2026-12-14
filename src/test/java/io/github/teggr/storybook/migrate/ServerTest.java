package io.github.teggr.storybook.migrate;

import static io.github.teggr.storybook.migrate.TestJson.mapper;

import static org.junit.jupiter.api.Assertions.*;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.servlet.autoconfigure.MultipartProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.web.server.autoconfigure.ServerProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.PropertySource;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import io.github.teggr.storybook.StorybookProperties;
import io.github.teggr.storybook.TestStorybookProperties;
import io.github.teggr.storybook.utils.storage.FileStorage;
import io.github.teggr.storybook.library.internal.LibraryService;
import static io.github.teggr.storybook.migrate.TestJson.object;
import static io.github.teggr.storybook.migrate.TestJson.text;

import io.github.teggr.storybook.tonie.internal.Credentials;
import io.github.teggr.storybook.tonie.internal.TonieService;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.youtube.media.MediaTools;

import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.*;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerTest {
    @TempDir Path root;
    private final ApplicationContextRunner configuration = new ApplicationContextRunner()
            .withUserConfiguration(SettingsTestConfiguration.class);

    @Configuration(proxyBeanMethods = false)
    @PropertySource("classpath:application.properties")
    @EnableConfigurationProperties({MultipartProperties.class, ServerProperties.class, StorybookProperties.class})
    static class SettingsTestConfiguration {}

    @Test void bindsDefaultAndOverriddenUploadLimits() {
        configuration.run(context -> {
            var multipart = context.getBean(MultipartProperties.class).createMultipartConfig();
            assertEquals(250L * 1024 * 1024, multipart.getMaxFileSize());
            assertEquals(251L * 1024 * 1024, multipart.getMaxRequestSize());
            assertEquals(0, multipart.getFileSizeThreshold());
        });
        configuration.withPropertyValues("spring.servlet.multipart.max-file-size=64MB",
                "spring.servlet.multipart.max-request-size=300MB")
                .run(context -> {
                    var multipart = context.getBean(MultipartProperties.class).createMultipartConfig();
                    assertEquals(64L * 1024 * 1024, multipart.getMaxFileSize());
                    assertEquals(300L * 1024 * 1024, multipart.getMaxRequestSize());
                });
    }
    @Test void springConfigurationOverridesPortAliasWithoutChangingDefaultStorage() {
        configuration.run(context -> {
            assertEquals(8080, context.getBean(ServerProperties.class).getPort());
            assertEquals(Path.of(".data").toAbsolutePath(), context.getBean(StorybookProperties.class).dataDirectory());
        });
        configuration.withPropertyValues("PORT=18080", "STORYBOOK_DATA=" + root.resolve("library"))
                .run(context -> {
                    assertEquals(18080, context.getBean(ServerProperties.class).getPort());
                    assertEquals(root.resolve("library").toAbsolutePath(), context.getBean(StorybookProperties.class).dataDirectory());
                });
        configuration.withPropertyValues("PORT=18080", "server.port=18081",
                "STORYBOOK_DATA=" + root.resolve("other"), "storybook.data=" + root.resolve("library"))
                .run(context -> {
                    assertEquals(18081, context.getBean(ServerProperties.class).getPort());
                    assertEquals(root.resolve("library").toAbsolutePath(), context.getBean(StorybookProperties.class).dataDirectory());
                });
        configuration.withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(
                new SystemEnvironmentPropertySource("testEnvironment", Map.of(
                        "PORT", "18080", "SERVER_PORT", "18081",
                        "STORYBOOK_DATA", root.resolve("library").toString()))))
                .run(context -> {
                    assertEquals(18081, context.getBean(ServerProperties.class).getPort());
                    assertEquals(root.resolve("library").toAbsolutePath(), context.getBean(StorybookProperties.class).dataDirectory());
                });
    }
    @Test void storybookPropertiesBindWithNoStandalonePathBean() {
        new ApplicationContextRunner().withUserConfiguration(SettingsTestConfiguration.class).run(context -> {
            assertEquals(Path.of(".data").toAbsolutePath(), context.getBean(StorybookProperties.class).dataDirectory());
            assertTrue(context.getBeansOfType(Path.class).isEmpty());
        });
        new ApplicationContextRunner()
                .withUserConfiguration(SettingsTestConfiguration.class)
                .withPropertyValues("storybook.data=relative-library")
                .run(context -> assertEquals(Path.of("relative-library").toAbsolutePath(),
                        context.getBean(StorybookProperties.class).dataDirectory()));
        new ApplicationContextRunner()
                .withUserConfiguration(SettingsTestConfiguration.class)
                .withPropertyValues("storybook.data=")
                .run(context -> assertEquals(Path.of("").toAbsolutePath(),
                        context.getBean(StorybookProperties.class).dataDirectory()));
    }
    @Test void requiresCsrfTokenForMutations() throws Exception {
        try (FixtureServer server = new FixtureServer(root, root.resolve("web"), 8080, new MediaTools(mapper()), new TonieService())) {
            assertEquals(200, server.handle(request("GET", "/api/config", Map.of("Host", "another.example"))).getStatus());
            assertEquals(403, server.handle(request("POST", "/api/jobs", Map.of("Host", "localhost:8080"))).getStatus());
            assertEquals(302, server.handle(request("GET", "/", Map.of("Host", "localhost:8080",
                    "Sec-Fetch-Site", "cross-site", "Sec-Fetch-Mode", "navigate", "Sec-Fetch-Dest", "document"))).getStatus());
            var config = server.handle(request("GET", "/api/config", Map.of("Host", "localhost:8080")));
            assertEquals(200, config.getStatus());
            String token = text(object(new String(config.getBody(), java.nio.charset.StandardCharsets.UTF_8)), "token");
            var headers = Map.of("Host", "localhost:8080", "X-CSRF-TOKEN", token, "Content-Type", "application/json");
            var saved = server.handle(FixtureServer.Request.of("POST", "/api/credentials", headers,
                    "{\"username\":\"person\",\"password\":\"secret\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            assertEquals(200, saved.getStatus());
            assertFalse(new String(saved.getBody(), java.nio.charset.StandardCharsets.UTF_8).contains("secret"));
            config = server.handle(request("GET", "/api/config", Map.of("Host", "localhost:8080")));
            String configBody = new String(config.getBody(), java.nio.charset.StandardCharsets.UTF_8);
            assertEquals(Boolean.TRUE, object(configBody).get("credentialsConfigured"));
            assertFalse(configBody.contains("secret"));
            var invalid = server.handle(request("POST", "/api/jobs",
                    Map.of("Host", "localhost:8080", "X-CSRF-TOKEN", token, "Content-Type", "application/json")));
            assertEquals(400, invalid.getStatus());
            assertEquals(400, server.handle(post("/api/credentials", headers, "{")).getStatus());
            assertEquals(200, server.handle(request("GET", "/api/library", Map.of("Host", "localhost:8080"))).getStatus());
        }
    }
    @Test void forwardedHttpsControlsSessionAndRememberMeCookieSecurity() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) { port = socket.getLocalPort(); }
        try (FixtureServer server = new FixtureServer(root, root.resolve("web"), port, new MediaTools(mapper()), new TonieService())) {
            server.start();
            URI loginUri = URI.create("http://127.0.0.1:" + port + "/login");
            HttpClient client = HttpClient.newHttpClient();
            for (boolean forwardedHttps : new boolean[] {false, true}) {
                var pageRequest = HttpRequest.newBuilder(loginUri);
                if (forwardedHttps) pageRequest.header("X-Forwarded-Proto", "https")
                        .header("X-Forwarded-For", "198.51.100.10");
                var page = client.send(pageRequest.GET().build(), HttpResponse.BodyHandlers.ofString());
                assertEquals(200, page.statusCode());
                String sessionCookie = page.headers().allValues("Set-Cookie").stream()
                        .filter(cookie -> cookie.startsWith("JSESSIONID=")).findFirst().orElseThrow();
                assertEquals(forwardedHttps, sessionCookie.toLowerCase(Locale.ROOT).contains("; secure"));
                var input = java.util.regex.Pattern.compile("<input\\b(?=[^>]*\\bname=\"_csrf\")[^>]*>")
                        .matcher(page.body());
                assertTrue(input.find());
                var csrf = java.util.regex.Pattern.compile("\\bvalue=\"([^\"]+)\"").matcher(input.group());
                assertTrue(csrf.find());
                String form = "username=articulate&password=change-me&remember-me=on&_csrf="
                        + URLEncoder.encode(csrf.group(1), StandardCharsets.UTF_8);
                var loginRequest = HttpRequest.newBuilder(loginUri)
                        .header("Cookie", sessionCookie.split(";", 2)[0])
                        .header("Content-Type", "application/x-www-form-urlencoded");
                if (forwardedHttps) loginRequest.header("X-Forwarded-Proto", "https")
                        .header("X-Forwarded-For", "198.51.100.10");
                var login = client.send(loginRequest.POST(HttpRequest.BodyPublishers.ofString(form)).build(),
                        HttpResponse.BodyHandlers.ofString());
                assertEquals(302, login.statusCode());
                String rememberCookie = login.headers().allValues("Set-Cookie").stream()
                        .filter(cookie -> cookie.startsWith("remember-me=")).findFirst().orElseThrow();
                assertEquals(forwardedHttps, rememberCookie.toLowerCase(Locale.ROOT).contains("; secure"));
            }
        }
    }
    @Test void ignoresForwardedHttpsFromUntrustedPeer() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) { port = socket.getLocalPort(); }
        try (FixtureServer server = new FixtureServer(root, root.resolve("web"), port, new MediaTools(mapper()),
                new TonieService(), Map.of("server.tomcat.remoteip.internal-proxies", "10\\.1\\.2\\.3"))) {
            server.start();
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/login"))
                    .header("X-Forwarded-Proto", "https").header("X-Forwarded-For", "198.51.100.10").GET().build();
            var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
            assertEquals(200, response.statusCode());
            String cookie = response.headers().allValues("Set-Cookie").stream()
                    .filter(value -> value.startsWith("JSESSIONID=")).findFirst().orElseThrow();
            assertFalse(cookie.toLowerCase(Locale.ROOT).contains("; secure"));
        }
    }
    @Test void streamsRangeBytesAndSupportsHeadOverHttp() throws Exception {
        String id;
        try (LibraryService library = new LibraryService(TestStorybookProperties.withData(root), mapper())) {
            id = library.publish(Files.writeString(library.staging.resolve("audio.mp3"), "abcdef"),
                    "Story", 1, "import").id();
        }
        int port;
        try (ServerSocket socket = new ServerSocket(0)) { port = socket.getLocalPort(); }
        try (FixtureServer server = new FixtureServer(root, root.resolve("web"), port, new MediaTools(mapper()), new TonieService())) {
            server.start();
            HttpClient client = authenticatedClient(port);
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
            response = client.send(HttpRequest.newBuilder(audio).header("Range", "bytes=-2").GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertArrayEquals("ef".getBytes(java.nio.charset.StandardCharsets.UTF_8), response.body());
            response = client.send(HttpRequest.newBuilder(audio).header("Range", "bytes=99-").GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(416, response.statusCode());
            assertEquals("bytes */6", response.headers().firstValue("Content-Range").orElseThrow());
            assertEquals("Invalid audio range.", new String(response.body(), java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    private static HttpClient authenticatedClient(int port) throws Exception {
        CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build();
        String base = "http://127.0.0.1:" + port;
        HttpResponse<String> loginPage = client.send(HttpRequest.newBuilder(URI.create(base + "/login"))
                .GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, loginPage.statusCode());
        var input = java.util.regex.Pattern.compile("<input\\b(?=[^>]*\\bname=\"_csrf\")[^>]*>")
                .matcher(loginPage.body());
        assertTrue(input.find(), "Login page should contain a CSRF token.");
        var csrf = java.util.regex.Pattern.compile("\\bvalue=\"([^\"]+)\"").matcher(input.group());
        assertTrue(csrf.find(), "Login page should contain a CSRF token value.");
        String form = "username=" + URLEncoder.encode("articulate", StandardCharsets.UTF_8)
                + "&password=" + URLEncoder.encode("change-me", StandardCharsets.UTF_8)
                + "&_csrf=" + URLEncoder.encode(csrf.group(1), StandardCharsets.UTF_8);
        HttpResponse<String> login = client.send(HttpRequest.newBuilder(URI.create(base + "/login"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(302, login.statusCode());
        return client;
    }

    @Test void servesMvcPagesAndHtmxAssetsOverHttp() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) { port = socket.getLocalPort(); }
        TonieService tonies = new TonieService() {
            @Override public  List<Map<String, Object>> list() {
                return List.of(Map.of("key", "fixture", "name", "Fixture bunny", "remaining", 5400,
                        "used", 30, "slots", 99, "revision", "test", "chapters", List.of()));
            }
        };
        try (FixtureServer server = new FixtureServer(root, root.resolve("missing-web"), port, new MediaTools(mapper()), tonies)) {
            new Credentials(new FileStorage(TestStorybookProperties.withData(root)), mapper()).save("fixture@example.com", "fixture-password");
            server.start();
            HttpClient client = authenticatedClient(port);
            URI base = URI.create("http://127.0.0.1:" + port);
            var start = client.send(HttpRequest.newBuilder(base.resolve("/stories")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(302, start.statusCode());
            String location = start.headers().firstValue("location").orElseThrow();
            var page = client.send(HttpRequest.newBuilder(base.resolve(location)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, page.statusCode(), page.body());
            assertTrue(page.body().contains("Your saved stories, ready for another adventure."));
            assertTrue(page.body().contains("No stories saved yet."));
            assertTrue(page.body().contains("hx-get=\"/stories/jobs?flow="));
            assertEquals(200, client.send(HttpRequest.newBuilder(
                    base.resolve("/webjars/htmx.org/2.0.10/dist/htmx.min.js")).GET().build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode());
        }
    }

    @Test void realMultipartUploadsEnforceExactLimitAndChunkedJsonIsBounded() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) { port = socket.getLocalPort(); }
        Path data = root.resolve("library");
        MediaTools media = new MediaTools(mapper()) {
            @Override public  double probe(Path file) { return 1; }
        };
        try (FixtureServer server = new FixtureServer(data, root.resolve("missing-web"), port, media, new TonieService())) {
            server.start();
            URI base = URI.create("http://127.0.0.1:" + port);
            HttpClient client = authenticatedClient(port);
            var config = client.send(HttpRequest.newBuilder(base.resolve("/api/config")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            String token = text(object(config.body()), "token");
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
                        .header("X-CSRF-TOKEN", token).header("Content-Type", "multipart/form-data; boundary=" + boundary)
                        .POST(body).build();
                var result = client.send(upload, HttpResponse.BodyHandlers.ofString());
                assertEquals(size == MediaTools.MAX_BYTES ? 201 : 413, result.statusCode(), result.body());
                if (size == MediaTools.MAX_BYTES)
                    assertEquals(size, ((Number) object(result.body()).get("bytes")).longValue());
                else assertEquals("MP3 files must be at most 250 MiB.", object(result.body()).get("error"));
            }
            byte[] oversized = ("{\"url\":\"" + "x".repeat(16_384) + "\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
            var chunked = HttpRequest.newBuilder(base.resolve("/api/preview")).header("X-CSRF-TOKEN", token)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new java.io.ByteArrayInputStream(oversized))).build();
            var result = client.send(chunked, HttpResponse.BodyHandlers.ofString());
            assertEquals(413, result.statusCode());
            assertEquals("Request is too large.", object(result.body()).get("error"));
            try (var entries = Files.list(data.resolve("staging"))) { assertEquals(0, entries.count()); }
        }
        try (LibraryService reopened = new LibraryService(TestStorybookProperties.withData(data), mapper())) { assertEquals(1, reopened.list("").size()); }
    }
    @Test void bindsTypedPreviewRequest() throws Exception {
        MediaTools media = new MediaTools(mapper()) {
            @Override public Preview preview(String url) {
                assertEquals("https://youtu.be/abcdefghijk", url);
                return new Preview("abcdefghijk", url, "Video", "Author", 30);
            }
        };
        try (FixtureServer server = new FixtureServer(root, root.resolve("web"), 8080, media, new TonieService())) {
            var config = server.handle(request("GET", "/api/config", Map.of("Host", "localhost:8080")));
            String token = text(object(new String(config.getBody(), java.nio.charset.StandardCharsets.UTF_8)), "token");
            var headers = Map.of("Host", "localhost:8080", "X-CSRF-TOKEN", token, "Content-Type", "application/json");
            var response = server.handle(post("/api/preview", headers, "{\"url\":\"https://youtu.be/abcdefghijk\"}"));
            assertEquals(200, response.getStatus());
            assertEquals("Video", object(new String(response.getBody(), java.nio.charset.StandardCharsets.UTF_8)).get("title"));
        }
    }
    @Test void upstreamJsonFailureIsNotReportedAsMalformedClientRequest() throws Exception {
        TonieService tonies = new TonieService() {
            @Override public List<Map<String, Object>> list() throws Exception {
                throw new com.fasterxml.jackson.core.JsonParseException(null, "upstream response");
            }
        };
        try (FixtureServer server = new FixtureServer(root, root.resolve("web"), 8080, new MediaTools(mapper()), tonies)) {
            var response = server.handle(request("GET", "/api/tonies", Map.of("Host", "localhost:8080")));
            assertEquals(502, response.getStatus());
            String body = new String(response.getBody(), java.nio.charset.StandardCharsets.UTF_8);
            assertFalse(body.contains("Malformed JSON request"));
            assertFalse(body.contains("upstream response"));
        }
    }
    @Test void storageFailuresDoNotExposeFilesystemDetails() throws Exception {
        try (FixtureServer server = new FixtureServer(root, root.resolve("web"), 8080, new MediaTools(mapper()), new TonieService())) {
            Files.writeString(root.resolve("records").resolve("audio").resolve("broken.json"), "{");
            var response = server.handle(request("GET", "/api/library", Map.of("Host", "localhost:8080")));
            assertEquals(502, response.getStatus());
            String error = text(object(new String(response.getBody(), java.nio.charset.StandardCharsets.UTF_8)), "error");
            assertEquals("The backend could not complete this request. Check its log.", error);
        }
    }
    @Test void validatesPositionOnlyForUploadJobs() throws Exception {
        MediaTools media = new MediaTools(mapper()) {
            @Override public Preview preview(String url) throws java.io.IOException { throw new java.io.IOException("Test stopped"); }
        };
        int index = 0;
        for (String position : List.of("1.5", "\"unused\"", "{\"unused\":true}")) {
            try (FixtureServer server = new FixtureServer(root.resolve("library-" + index++), root.resolve("web"),
                    8080, media, new TonieService())) {
                var config = server.handle(request("GET", "/api/config", Map.of("Host", "localhost:8080")));
                String token = text(object(new String(config.getBody(), java.nio.charset.StandardCharsets.UTF_8)), "token");
                var headers = Map.of("Host", "localhost:8080", "X-CSRF-TOKEN", token, "Content-Type", "application/json");
                var response = server.handle(post("/api/jobs", headers,
                        "{\"url\":\"https://youtu.be/abcdefghijk\",\"mode\":\"library\",\"title\":\"Video\",\"position\":" + position + "}"));
                assertEquals(202, response.getStatus(), position);
                assertEquals(0, object(new String(response.getBody(), java.nio.charset.StandardCharsets.UTF_8)).get("position"));
            }
        }
        try (FixtureServer server = new FixtureServer(root.resolve("upload"), root.resolve("web"),
                8080, media, new TonieService())) {
            var config = server.handle(request("GET", "/api/config", Map.of("Host", "localhost:8080")));
            String token = text(object(new String(config.getBody(), java.nio.charset.StandardCharsets.UTF_8)), "token");
            var headers = Map.of("Host", "localhost:8080", "X-CSRF-TOKEN", token, "Content-Type", "application/json");
            String job = "{\"url\":\"https://youtu.be/abcdefghijk\",\"title\":\"Video\",\"tonie\":\"test\",\"revision\":\"r\",\"position\":";
            var invalid = server.handle(post("/api/jobs", headers, job + "1.5}"));
            assertEquals(400, invalid.getStatus());
            assertEquals("position must be a whole number.",
                    object(new String(invalid.getBody(), java.nio.charset.StandardCharsets.UTF_8)).get("error"));
            assertEquals(202, server.handle(post("/api/jobs", headers, job + "1.0}")).getStatus());
        }
    }
    @Test void exposesSortedLibraryMetadataAndLocalArtwork() throws Exception {
        String id;
        byte[] artwork = {1, 2, 3};
        try (LibraryService lib = new LibraryService(TestStorybookProperties.withData(root), mapper())) {
            var z = lib.publish(Files.writeString(lib.staging.resolve("z.mp3"), "z"), "Zebra", 30, "import");
            var a = lib.publish(Files.writeString(lib.staging.resolve("a.mp3"), "a"), "Apple", 20, "youtube", "Creator");
            id = a.id();
            lib.saveArtwork(id, artwork);
            assertNotEquals(z.id(), id);
        }
        try (FixtureServer server = new FixtureServer(root, root.resolve("web"), 8080, new MediaTools(mapper()), new TonieService())) {
            var headers = Map.of("Host", "localhost:8080");
            var response = server.handle(request("GET", "/api/library?sort=title", headers));
            assertEquals(200, response.getStatus());
            var items = (List<?>) object(new String(response.getBody(), java.nio.charset.StandardCharsets.UTF_8)).get("items");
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
        MediaTools media = new MediaTools(mapper()) {
            @Override public Preview preview(String url) { return new Preview("abcdefghijk", url, "Video", "Author", 30); }
        };
        TonieService tonies = new TonieService() {
            @Override public Map<String, Object> destination(String key) throws Exception {
                entered.countDown();
                release.await(5, TimeUnit.SECONDS);
                throw new Problem(409, "Test ended");
            }
        };
        try (FixtureServer server = new FixtureServer(root, root.resolve("web"), 8080, media, tonies)) {
            var config = server.handle(request("GET", "/api/config", Map.of("Host", "localhost:8080")));
            String token = text(object(new String(config.getBody(), java.nio.charset.StandardCharsets.UTF_8)), "token");
            var headers = Map.of("Host", "localhost:8080", "X-CSRF-TOKEN", token, "Content-Type", "application/json");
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
}
