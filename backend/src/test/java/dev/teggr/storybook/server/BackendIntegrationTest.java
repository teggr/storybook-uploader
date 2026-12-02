package dev.teggr.storybook.server;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.context.annotation.Import;
import org.junit.jupiter.api.BeforeEach;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.support.AbstractTestExecutionListener;
import dev.teggr.storybook.ApiContracts.JobRequest;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {"server.address=127.0.0.1", "server.port=8080", "storybook.allowed-hosts=xps-homelab",
        "storybook.app-origin=http://xps-homelab", "AUTH0_DOMAIN=tenant.example", "AUTH0_CLIENT_ID=client-id",
        "AUTH0_AUDIENCE=https://api.example/", "AUTH0_ALLOWED_SUBJECTS=auth0|allowed"})
@AutoConfigureMockMvc
@Import(TestAuth.Configuration.class)
@DirtiesContext
@TestExecutionListeners(listeners = BackendIntegrationTest.Cleanup.class,
        mergeMode = TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BackendIntegrationTest {
    private static final Path root = createTempDirectory();
    @Autowired MockMvc mvc;
    @Autowired WebApplicationContext webContext;
    @Autowired Library library;
    @Autowired Jobs jobs;

    @BeforeEach
    void setupMvc() {
        mvc = MockMvcBuilders.webAppContextSetup(webContext).apply(springSecurity())
                .defaultRequest(get("/").header("Authorization", "Bearer " + TestAuth.token())).build();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        try {
            Path web = Files.createDirectories(root.resolve("web"));
            Files.writeString(web.resolve("index.html"), "fixture webapp");
            registry.add("storybook.data", () -> root.resolve("data").toString());
            registry.add("storybook.web-root", web::toString);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    static class Cleanup extends AbstractTestExecutionListener {
        @Override public int getOrder() { return 1000; }
        @Override public void afterTestClass(TestContext context) throws Exception {
            try {
                try (Library reopened = new Library(root.resolve("data"))) {
                    assertNotNull(reopened.list(""));
                }
            } finally {
                MediaTools.clean(root);
            }
        }
    }

    private static Path createTempDirectory() {
        try {
            return Files.createTempDirectory("storybook-backend-test-");
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    @Test
    void springPipelineProtectsApiAndHostedFiles() throws Exception {
        assertEquals(403, mvc.perform(get("/api/config").header("Host", "evil.example")).andReturn().getResponse().getStatus());
        assertEquals(403, mvc.perform(get("/").header("Host", "evil.example")).andReturn().getResponse().getStatus());
        assertEquals(403, mvc.perform(get("/api/config").header("Host", "localhost:8080")
                .header("Origin", "https://evil.example")).andReturn().getResponse().getStatus());
        assertEquals(403, mvc.perform(get("/api/config").header("Host", "localhost:8080")
                .header("Sec-Fetch-Site", "cross-site")).andReturn().getResponse().getStatus());
        assertEquals(403, mvc.perform(post("/api/credentials").header("Host", "localhost:8080")
                .contentType("application/json").content("{}")).andReturn().getResponse().getStatus());

        MockHttpServletResponse page = mvc.perform(get("/").header("Host", "localhost:8080")).andReturn().getResponse();
        assertEquals(200, page.getStatus());
        assertEquals("fixture webapp", page.getContentAsString());
        assertEquals("DENY", page.getHeader("X-Frame-Options"));
        assertEquals(200, mvc.perform(get("/").header("Host", "localhost:8080")
                .header("Sec-Fetch-Site", "cross-site").header("Sec-Fetch-Mode", "navigate")
                .header("Sec-Fetch-Dest", "document")).andReturn().getResponse().getStatus());
    }

    @Test
    void actuatorHealthIsAvailableOnlyThroughLocalhost() throws Exception {
        MockHttpServletResponse health = mvc.perform(get("/actuator/health").header("Host", "localhost:8080"))
                .andReturn().getResponse();
        assertEquals(200, health.getStatus());
        assertEquals("UP", Json.object(health.getContentAsString()).get("status"));
        assertEquals(403, mvc.perform(get("/actuator/health").header("Host", "evil.example"))
                .andReturn().getResponse().getStatus());
    }

    @Test
    void bearerAuthenticationAndAllowlistAreEnforced() throws Exception {
        var raw = MockMvcBuilders.webAppContextSetup(webContext).apply(springSecurity()).build();
        var config = raw.perform(get("/api/auth/config").header("Host", "localhost:8080")).andReturn().getResponse();
        assertEquals(200, config.getStatus());
        assertEquals(java.util.Map.of("domain", "tenant.example", "clientId", "client-id",
                "audience", "https://api.example/"), Json.object(config.getContentAsString()));
        for (String path : new String[] {"/api/config", "/api/library", "/api/missing", "/api/audio/123"}) {
            assertEquals(401, raw.perform(get(path).header("Host", "localhost:8080")).andReturn().getResponse().getStatus());
        }
        assertEquals(401, raw.perform(post("/api/jobs").header("Host", "localhost:8080"))
                .andReturn().getResponse().getStatus());
        assertEquals(401, raw.perform(post("/api/auth/config").header("Host", "localhost:8080"))
                .andReturn().getResponse().getStatus());
        assertEquals(403, raw.perform(get("/api/config").header("Host", "localhost:8080")
                .header("Authorization", "Bearer " + TestAuth.sign(TestAuth.claims().subject("auth0|other").build(), TestAuth.KEY)))
                .andReturn().getResponse().getStatus());
        assertEquals(403, raw.perform(post("/api/jobs").header("Host", "localhost:8080")
                .header("Authorization", "Bearer " + TestAuth.token())).andReturn().getResponse().getStatus());
        assertEquals(200, raw.perform(get("/api/config").header("Host", "localhost:8080")
                .header("Authorization", "Bearer " + TestAuth.token())).andReturn().getResponse().getStatus());

        var invalid = java.util.List.of(
                "not-a-jwt",
                TestAuth.hmacToken(),
                TestAuth.sign(TestAuth.claims().build(), TestAuth.key()),
                TestAuth.sign(TestAuth.claims().issuer("https://other.example/").build(), TestAuth.KEY),
                TestAuth.sign(TestAuth.claims().audience(java.util.List.of()).build(), TestAuth.KEY),
                TestAuth.sign(TestAuth.claims().audience("client-id").build(), TestAuth.KEY),
                TestAuth.sign(TestAuth.claims().audience(java.util.List.of("client-id", "https://api.example/")).build(), TestAuth.KEY),
                TestAuth.sign(TestAuth.claims().subject(null).build(), TestAuth.KEY),
                TestAuth.sign(TestAuth.claims().subject("").build(), TestAuth.KEY),
                TestAuth.sign(TestAuth.claims().expirationTime(null).build(), TestAuth.KEY),
                TestAuth.sign(TestAuth.claims().expirationTime(java.util.Date.from(java.time.Instant.now().minusSeconds(1))).build(), TestAuth.KEY),
                TestAuth.sign(TestAuth.claims().notBeforeTime(java.util.Date.from(java.time.Instant.now().plusSeconds(120))).build(), TestAuth.KEY));
        for (String token : invalid) {
            var response = raw.perform(get("/api/config").header("Host", "localhost:8080")
                    .header("Authorization", "Bearer " + token)).andReturn().getResponse();
            assertEquals(401, response.getStatus());
            assertFalse(response.getContentAsString().contains(token));
        }
    }

    @Test
    void proxyOriginIsExplicitAndForwardingHeadersAreIgnored() throws Exception {
        var env = new org.springframework.mock.env.MockEnvironment()
                .withProperty("STORYBOOK_ALLOWED_HOSTS", "app.example")
                .withProperty("STORYBOOK_APP_ORIGIN", "https://app.example");
        var security = new LocalSecurity(new AppSettings(env));
        var request = new org.springframework.mock.web.MockHttpServletRequest("GET", "/api/config");
        request.addHeader("Host", "app.example");
        request.addHeader("Origin", "https://app.example");
        request.addHeader("X-Forwarded-Proto", "http");
        assertDoesNotThrow(() -> security.checkOrigin(request));
        request.removeHeader("Origin");
        request.addHeader("Origin", "http://app.example");
        request.addHeader("Forwarded", "proto=http;host=app.example");
        assertThrows(Problem.class, () -> security.checkOrigin(request));
    }

    @Test
    void configuredProxyHostIsAcceptedWithSameOriginOnly() throws Exception {
        assertEquals(200, mvc.perform(get("/").header("Host", "xps-homelab")).andReturn().getResponse().getStatus());
        assertEquals(200, mvc.perform(get("/api/config").header("Host", "xps-homelab")
                .header("Origin", "http://xps-homelab")).andReturn().getResponse().getStatus());
        assertEquals(403, mvc.perform(get("/api/config").header("Host", "xps-homelab")
                .header("Origin", "http://evil.example")).andReturn().getResponse().getStatus());
        assertEquals(403, mvc.perform(get("/").header("Host", "xps-homelab:8080")).andReturn().getResponse().getStatus());
    }

    @Test
    void springControllersKeepJsonAndErrorContracts() throws Exception {
        MockHttpServletResponse config = mvc.perform(get("/api/config").header("Host", "localhost:8080")).andReturn().getResponse();
        assertEquals(200, config.getStatus());
        var configBody = Json.object(config.getContentAsString());
        String token = Json.text(configBody, "token");
        assertFalse(token.isBlank());
        assertEquals(MediaTools.MAX_BYTES, ((Number) configBody.get("maxImportBytes")).longValue());
        assertTrue(configBody.get("credentialsConfigured") instanceof Boolean);
        assertEquals("no-store", config.getHeader("Cache-Control"));
        MockHttpServletResponse saved = mvc.perform(post("/api/credentials").header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).contentType("application/json")
                .content("{\"username\":\"person\",\"password\":\"secret\",\"unknown\":\"ignored\"}")).andReturn().getResponse();
        assertEquals(200, saved.getStatus());
        assertFalse(saved.getContentAsString().contains("secret"));
        assertEquals(Boolean.TRUE, Json.object(saved.getContentAsString()).get("configured"));

        MockHttpServletResponse malformed = mvc.perform(post("/api/credentials").header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).contentType("application/json").content("{"))
                .andReturn().getResponse();
        assertEquals(400, malformed.getStatus());
        assertEquals("Malformed JSON request.", Json.object(malformed.getContentAsString()).get("error"));
        MockHttpServletResponse missing = mvc.perform(get("/api/missing").header("Host", "localhost:8080")).andReturn().getResponse();
        assertEquals(404, missing.getStatus());
        assertEquals("Not found.", Json.object(missing.getContentAsString()).get("error"));

        var item = library.publish(Files.writeString(library.staging.resolve("integration.mp3"), "audio"),
                "Integration story", 12, "import");
        MockHttpServletResponse listed = mvc.perform(get("/api/library?sort=title").header("Host", "localhost:8080"))
                .andReturn().getResponse();
        assertEquals(200, listed.getStatus());
        assertTrue(listed.getContentAsString().contains(item.id()));

        var pending = mvc.perform(get("/api/audio/" + item.id()).header("Host", "localhost:8080")
                .header("Range", "bytes=1-2")).andReturn();
        pending.getAsyncResult(5000);
        MockHttpServletResponse range = mvc.perform(asyncDispatch(pending)).andReturn().getResponse();
        assertEquals(206, range.getStatus());
        assertEquals("bytes 1-2/5", range.getHeader("Content-Range"));
        assertEquals(206, mvc.perform(head("/api/audio/" + item.id()).header("Host", "localhost:8080")
                .header("Range", "bytes=1-2")).andReturn().getResponse().getStatus());
        assertEquals(416, mvc.perform(get("/api/audio/" + item.id()).header("Host", "localhost:8080")
                .header("Range", "bytes=9-")).andReturn().getResponse().getStatus());
    }

    @Test
    void typedPreviewBindingKeepsRequestGuardsAndJsonErrors() throws Exception {
        MockHttpServletResponse config = mvc.perform(get("/api/config").header("Host", "localhost:8080")).andReturn().getResponse();
        String token = Json.text(Json.object(config.getContentAsString()), "token");
        MockHttpServletResponse invalidType = mvc.perform(post("/api/preview").header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).contentType("application/json").content("{\"url\":123}"))
                .andReturn().getResponse();
        assertEquals(400, invalidType.getStatus());
        assertFalse(Json.text(Json.object(invalidType.getContentAsString()), "error").isBlank());
        MockHttpServletResponse blank = mvc.perform(post("/api/preview").header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).contentType("application/json").content("{\"url\":\"  \"}"))
                .andReturn().getResponse();
        assertEquals(400, blank.getStatus());
        assertEquals("Enter a YouTube video link (watch, shorts or youtu.be), not a playlist.",
                Json.object(blank.getContentAsString()).get("error"));
        MockHttpServletResponse malformed = mvc.perform(post("/api/preview").header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).contentType("application/json").content("{"))
                .andReturn().getResponse();
        assertEquals(400, malformed.getStatus());
        assertEquals("Malformed JSON request.", Json.object(malformed.getContentAsString()).get("error"));
        MockHttpServletResponse wrongType = mvc.perform(post("/api/preview").header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).contentType("text/plain").content("{}"))
                .andReturn().getResponse();
        assertEquals(415, wrongType.getStatus());
        MockHttpServletResponse tooLarge = mvc.perform(post("/api/preview").header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).contentType("application/json")
                .content("{\"url\":\"" + "x".repeat(16_384) + "\"}")).andReturn().getResponse();
        assertEquals(413, tooLarge.getStatus());
    }

    @Test
    void typedMutationBodiesRetainValidationErrors() throws Exception {
        MockHttpServletResponse config = mvc.perform(get("/api/config").header("Host", "localhost:8080")).andReturn().getResponse();
        String token = Json.text(Json.object(config.getContentAsString()), "token");
        MockHttpServletResponse credentials = mvc.perform(post("/api/credentials").header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).contentType("application/json")
                .content("{\"username\":\" \",\"password\":\"secret\"}")).andReturn().getResponse();
        assertEquals(400, credentials.getStatus());
        assertEquals("Enter a valid Tonie account username and password.",
                Json.object(credentials.getContentAsString()).get("error"));
        MockHttpServletResponse position = mvc.perform(post("/api/tonies/delete-chapter").header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).contentType("application/json")
                .content("{\"tonie\":\"test\",\"revision\":\"r\"}")).andReturn().getResponse();
        assertEquals(400, position.getStatus());
        assertEquals("position must be a whole number.", Json.object(position.getContentAsString()).get("error"));
        MockHttpServletResponse fractional = mvc.perform(post("/api/jobs").header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).contentType("application/json")
                .content("{\"position\":1.5}")).andReturn().getResponse();
        assertEquals(400, fractional.getStatus());
        assertFalse(Json.text(Json.object(fractional.getContentAsString()), "error").isBlank());
    }

    @Test
    void restoreEndpointKeepsExportedIdentityAndRejectsUnsafeInput() throws Exception {
        Path mp3 = root.resolve("restore-sample.mp3");
        MediaTools.run(java.util.List.of(MediaTools.env("FFMPEG", "ffmpeg"), "-nostdin", "-v", "error", "-y", "-f", "lavfi",
                "-i", "sine=frequency=440:duration=1", "-codec:a", "libmp3lame", mp3.toString()),
                java.time.Duration.ofSeconds(20), line -> {});
        var jpeg = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_RGB), "jpg", jpeg);
        String token = Json.text(Json.object(mvc.perform(get("/api/config").header("Host", "localhost:8080"))
                .andReturn().getResponse().getContentAsString()), "token");
        String id = java.util.UUID.randomUUID().toString();
        var audio = new org.springframework.mock.web.MockMultipartFile("file", "audio.mp3", "audio/mpeg", Files.readAllBytes(mp3));
        var art = new org.springframework.mock.web.MockMultipartFile("artwork", "artwork.jpg", "image/jpeg", jpeg.toByteArray());
        var request = multipart("/api/library/restore").file(audio).file(art).header("Host", "localhost:8080")
                .param("id", id).param("title", "Restored story").param("created", "2020-05-01T10:00:00Z")
                .param("source", "https://youtu.be/abc").param("creator", "Creator");

        assertEquals(403, mvc.perform(multipart("/api/library/restore").file(audio).header("Host", "localhost:8080")
                .param("id", id).param("title", "No token").param("created", "2020-05-01T10:00:00Z"))
                .andReturn().getResponse().getStatus());
        MockHttpServletResponse created = mvc.perform(request.header("X-Storybook-Token", token)).andReturn().getResponse();
        assertEquals(201, created.getStatus(), created.getContentAsString());
        var view = Json.object(created.getContentAsString());
        assertEquals(id, view.get("id"));
        assertEquals("2020-05-01T10:00:00Z", view.get("created"));
        assertEquals("https://youtu.be/abc", view.get("source"));
        assertEquals("Creator", view.get("creator"));
        assertEquals("/api/artwork/" + id, view.get("artwork"));
        assertArrayEquals(jpeg.toByteArray(), mvc.perform(get("/api/artwork/" + id).header("Host", "localhost:8080"))
                .andReturn().getResponse().getContentAsByteArray());

        MockHttpServletResponse duplicate = mvc.perform(multipart("/api/library/restore").file(audio).header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).param("id", id).param("title", "Again").param("created", "2021-01-01T00:00:00Z"))
                .andReturn().getResponse();
        assertEquals(409, duplicate.getStatus());
        assertTrue(Json.text(Json.object(duplicate.getContentAsString()), "error").contains("already in the library"));
        assertEquals("Restored story", library.get(id).title());

        assertEquals(400, mvc.perform(multipart("/api/library/restore").header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).param("id", java.util.UUID.randomUUID().toString())
                .param("title", "No file").param("created", "2020-01-01T00:00:00Z")).andReturn().getResponse().getStatus());
        assertEquals(400, mvc.perform(multipart("/api/library/restore").file(audio).header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).param("id", "not-a-uuid").param("title", "Bad id")
                .param("created", "2020-01-01T00:00:00Z")).andReturn().getResponse().getStatus());
        var badArt = new org.springframework.mock.web.MockMultipartFile("artwork", "artwork.jpg", "image/jpeg", new byte[] {1, 2, 3, 4});
        assertEquals(400, mvc.perform(multipart("/api/library/restore").file(audio).file(badArt).header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).param("id", java.util.UUID.randomUUID().toString())
                .param("title", "Bad art").param("created", "2020-01-01T00:00:00Z")).andReturn().getResponse().getStatus());
        library.delete(id);
    }

    @Test
    void activeJobRejectsValidJsonBeforeTypedBinding() throws Exception {
        var item = library.publish(Files.writeString(library.staging.resolve("busy.mp3"), "audio"),
                "Busy story", 12, "import");
        MockHttpServletResponse config = mvc.perform(get("/api/config").header("Host", "localhost:8080")).andReturn().getResponse();
        String token = Json.text(Json.object(config.getContentAsString()), "token");
        synchronized (jobs) {
            // Hold the library until its test item is deleted so the worker never reaches Tonie.
            synchronized (library) {
                jobs.start(new JobRequest(null, item.id(), "upload", "Busy story", "test", "revision", 0));
                try {
                    MockHttpServletResponse busy = mvc.perform(post("/api/jobs").header("Host", "localhost:8080")
                            .header("X-Storybook-Token", token).contentType("application/json")
                            .content("{\"mode\":123}")).andReturn().getResponse();
                    assertEquals(409, busy.getStatus());
                    assertEquals("Another audio job is active. Wait for it to finish.",
                            Json.object(busy.getContentAsString()).get("error"));
                    MockHttpServletResponse malformed = mvc.perform(post("/api/jobs").header("Host", "localhost:8080")
                            .header("X-Storybook-Token", token).contentType("application/json").content("{"))
                            .andReturn().getResponse();
                    assertEquals(400, malformed.getStatus());
                    assertEquals("Malformed JSON request.", Json.object(malformed.getContentAsString()).get("error"));
                } finally {
                    library.delete(item.id());
                }
            }
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (jobs.busy() && System.nanoTime() < deadline) Thread.sleep(10);
        assertFalse(jobs.busy(), "Job did not finish");
    }
}
