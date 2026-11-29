package dev.teggr.storybook.server;

import com.codename1.backend.Backend;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.DynamicPropertyRegistry;
import com.codename1.backend.test.DynamicPropertySource;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockResponse;
import dev.teggr.storybook.ApiContracts.JobRequest;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.TestInstance;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.head;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.*;

@BackendTest(properties = {"cn1.server.address=127.0.0.1", "cn1.server.port=8080"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BackendIntegrationTest {
    private static final Path root = createTempDirectory();
    @Autowired MockMvc mvc;
    @Autowired Library library;
    @Autowired Jobs jobs;
    @Autowired Backend backend;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        try {
            Path web = Files.createDirectories(root.resolve("web"));
            Files.writeString(web.resolve("index.html"), "fixture webapp");
            registry.add("storybook.data", () -> root.resolve("data").toString());
            registry.add("cn1.webapp.root", web::toString);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    @AfterAll
    void stopBackend() throws Exception {
        try {
            backend.stop();
            try (Library reopened = new Library(root.resolve("data"))) {
                assertNotNull(reopened.list(""));
            }
        } finally {
            MediaTools.clean(root);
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
    void generatedPipelineProtectsApiAndHostedFiles() throws Exception {
        assertEquals(403, mvc.perform(get("/api/config").header("Host", "evil.example")).andReturn().getResponse().getStatus());
        assertEquals(403, mvc.perform(get("/").header("Host", "evil.example")).andReturn().getResponse().getStatus());
        assertEquals(403, mvc.perform(get("/api/config").header("Host", "localhost:8080")
                .header("Origin", "https://evil.example")).andReturn().getResponse().getStatus());
        assertEquals(403, mvc.perform(get("/api/config").header("Host", "localhost:8080")
                .header("Sec-Fetch-Site", "cross-site")).andReturn().getResponse().getStatus());
        assertEquals(403, mvc.perform(post("/api/credentials").header("Host", "localhost:8080")
                .contentType("application/json").content("{}")).andReturn().getResponse().getStatus());

        MockResponse page = mvc.perform(get("/").header("Host", "localhost:8080")).andReturn().getResponse();
        assertEquals(200, page.getStatus());
        assertEquals("fixture webapp", page.getContentAsString());
        assertEquals("DENY", page.getHeader("X-Frame-Options"));
        assertEquals(200, mvc.perform(get("/").header("Host", "localhost:8080")
                .header("Sec-Fetch-Site", "cross-site").header("Sec-Fetch-Mode", "navigate")
                .header("Sec-Fetch-Dest", "document")).andReturn().getResponse().getStatus());
    }

    @Test
    void generatedControllersKeepJsonAndErrorContracts() throws Exception {
        MockResponse config = mvc.perform(get("/api/config").header("Host", "localhost:8080")).andReturn().getResponse();
        assertEquals(200, config.getStatus());
        var configBody = Json.object(config.getContentAsString());
        String token = Json.text(configBody, "token");
        assertFalse(token.isBlank());
        assertEquals(MediaTools.MAX_BYTES, ((Number) configBody.get("maxImportBytes")).longValue());
        assertTrue(configBody.get("credentialsConfigured") instanceof Boolean);
        assertEquals("no-store", config.getHeader("Cache-Control"));
        MockResponse saved = mvc.perform(post("/api/credentials").header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).contentType("application/json")
                .content("{\"username\":\"person\",\"password\":\"secret\"}")).andReturn().getResponse();
        assertEquals(200, saved.getStatus());
        assertFalse(saved.getContentAsString().contains("secret"));
        assertEquals(Boolean.TRUE, Json.object(saved.getContentAsString()).get("configured"));

        MockResponse malformed = mvc.perform(post("/api/credentials").header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).contentType("application/json").content("{"))
                .andReturn().getResponse();
        assertEquals(400, malformed.getStatus());
        assertEquals("Malformed JSON request.", Json.object(malformed.getContentAsString()).get("error"));
        MockResponse missing = mvc.perform(get("/api/missing").header("Host", "localhost:8080")).andReturn().getResponse();
        assertEquals(404, missing.getStatus());
        assertEquals("Not found.", Json.object(missing.getContentAsString()).get("error"));

        var item = library.publish(Files.writeString(library.staging.resolve("integration.mp3"), "audio"),
                "Integration story", 12, "import");
        MockResponse listed = mvc.perform(get("/api/library?sort=title").header("Host", "localhost:8080"))
                .andReturn().getResponse();
        assertEquals(200, listed.getStatus());
        assertTrue(listed.getContentAsString().contains(item.id()));

        MockResponse range = mvc.perform(get("/api/audio/" + item.id()).header("Host", "localhost:8080")
                .header("Range", "bytes=1-2")).andReturn().getResponse();
        assertEquals(206, range.getStatus());
        assertEquals("bytes 1-2/5", range.getHeader("Content-Range"));
        assertEquals(206, mvc.perform(head("/api/audio/" + item.id()).header("Host", "localhost:8080")
                .header("Range", "bytes=1-2")).andReturn().getResponse().getStatus());
        assertEquals(416, mvc.perform(get("/api/audio/" + item.id()).header("Host", "localhost:8080")
                .header("Range", "bytes=9-")).andReturn().getResponse().getStatus());
    }

    @Test
    void typedPreviewBindingKeepsRequestGuardsAndJsonErrors() throws Exception {
        MockResponse config = mvc.perform(get("/api/config").header("Host", "localhost:8080")).andReturn().getResponse();
        String token = Json.text(Json.object(config.getContentAsString()), "token");
        MockResponse invalidType = mvc.perform(post("/api/preview").header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).contentType("application/json").content("{\"url\":123}"))
                .andReturn().getResponse();
        assertEquals(400, invalidType.getStatus());
        assertFalse(Json.text(Json.object(invalidType.getContentAsString()), "error").isBlank());
        MockResponse blank = mvc.perform(post("/api/preview").header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).contentType("application/json").content("{\"url\":\"  \"}"))
                .andReturn().getResponse();
        assertEquals(400, blank.getStatus());
        assertEquals("Enter a YouTube video link (watch, shorts or youtu.be), not a playlist.",
                Json.object(blank.getContentAsString()).get("error"));
        MockResponse malformed = mvc.perform(post("/api/preview").header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).contentType("application/json").content("{"))
                .andReturn().getResponse();
        assertEquals(400, malformed.getStatus());
        assertEquals("Malformed JSON request.", Json.object(malformed.getContentAsString()).get("error"));
        MockResponse wrongType = mvc.perform(post("/api/preview").header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).contentType("text/plain").content("{}"))
                .andReturn().getResponse();
        assertEquals(415, wrongType.getStatus());
        MockResponse tooLarge = mvc.perform(post("/api/preview").header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).contentType("application/json")
                .content("{\"url\":\"" + "x".repeat(16_384) + "\"}")).andReturn().getResponse();
        assertEquals(413, tooLarge.getStatus());
    }

    @Test
    void typedMutationBodiesRetainValidationErrors() throws Exception {
        MockResponse config = mvc.perform(get("/api/config").header("Host", "localhost:8080")).andReturn().getResponse();
        String token = Json.text(Json.object(config.getContentAsString()), "token");
        MockResponse credentials = mvc.perform(post("/api/credentials").header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).contentType("application/json")
                .content("{\"username\":\" \",\"password\":\"secret\"}")).andReturn().getResponse();
        assertEquals(400, credentials.getStatus());
        assertEquals("Enter a valid Tonie account username and password.",
                Json.object(credentials.getContentAsString()).get("error"));
        MockResponse position = mvc.perform(post("/api/tonies/delete-chapter").header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).contentType("application/json")
                .content("{\"tonie\":\"test\",\"revision\":\"r\"}")).andReturn().getResponse();
        assertEquals(400, position.getStatus());
        assertEquals("position must be a whole number.", Json.object(position.getContentAsString()).get("error"));
        MockResponse fractional = mvc.perform(post("/api/jobs").header("Host", "localhost:8080")
                .header("X-Storybook-Token", token).contentType("application/json")
                .content("{\"position\":1.5}")).andReturn().getResponse();
        assertEquals(400, fractional.getStatus());
        assertFalse(Json.text(Json.object(fractional.getContentAsString()), "error").isBlank());
    }

    @Test
    void activeJobRejectsValidJsonBeforeTypedBinding() throws Exception {
        var item = library.publish(Files.writeString(library.staging.resolve("busy.mp3"), "audio"),
                "Busy story", 12, "import");
        MockResponse config = mvc.perform(get("/api/config").header("Host", "localhost:8080")).andReturn().getResponse();
        String token = Json.text(Json.object(config.getContentAsString()), "token");
        synchronized (jobs) {
            // Hold the library until its test item is deleted so the worker never reaches Tonie.
            synchronized (library) {
                jobs.start(new JobRequest(null, item.id(), "upload", "Busy story", "test", "revision", 0));
                try {
                    MockResponse busy = mvc.perform(post("/api/jobs").header("Host", "localhost:8080")
                            .header("X-Storybook-Token", token).contentType("application/json")
                            .content("{\"mode\":123}")).andReturn().getResponse();
                    assertEquals(409, busy.getStatus());
                    assertEquals("Another audio job is active. Wait for it to finish.",
                            Json.object(busy.getContentAsString()).get("error"));
                    MockResponse malformed = mvc.perform(post("/api/jobs").header("Host", "localhost:8080")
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
