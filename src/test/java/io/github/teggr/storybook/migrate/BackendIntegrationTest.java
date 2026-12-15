package io.github.teggr.storybook.migrate;

import io.github.teggr.storybook.TestStorybookProperties;

import static io.github.teggr.storybook.migrate.TestJson.mapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.support.AbstractTestExecutionListener;
import org.springframework.security.test.context.support.WithMockUser;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.ObjectMapper;

import io.github.teggr.storybook.library.internal.LibraryService;

import static io.github.teggr.storybook.migrate.TestJson.object;
import io.github.teggr.storybook.youtube.media.MediaTools;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {"server.address=127.0.0.1", "server.port=8080"})
@AutoConfigureMockMvc
@WithMockUser
@DirtiesContext
@TestExecutionListeners(listeners = BackendIntegrationTest.Cleanup.class,
        mergeMode = TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BackendIntegrationTest {
    private static final Path root = createTempDirectory();
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("storybook.data", () -> root.resolve("data").toString());
    }

    static class Cleanup extends AbstractTestExecutionListener {
        @Override public int getOrder() { return 1000; }
        @Override public void afterTestClass(TestContext context) throws Exception {
            try {
                try (LibraryService reopened = new LibraryService(TestStorybookProperties.withData(root.resolve("data")), mapper())) {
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
    void springPipelineProtectsHostedFiles() throws Exception {
        assertEquals(302, mvc.perform(get("/").header("Host", "another.example")).andReturn().getResponse().getStatus());

        MockHttpServletResponse page = mvc.perform(get("/").header("Host", "localhost:8080")).andReturn().getResponse();
        assertEquals(302, page.getStatus());
        assertTrue(page.getRedirectedUrl().startsWith("/library?flow="));
        assertEquals("DENY", page.getHeader("X-Frame-Options"));
        assertEquals(302, mvc.perform(get("/").header("Host", "localhost:8080")
                .header("Sec-Fetch-Site", "cross-site").header("Sec-Fetch-Mode", "navigate")
                .header("Sec-Fetch-Dest", "document")).andReturn().getResponse().getStatus());
    }

    @Test
    void actuatorHealthIsAvailableWithoutAHostAllowlist() throws Exception {
        MockHttpServletResponse health = mvc.perform(get("/actuator/health").header("Host", "localhost:8080"))
                .andReturn().getResponse();
        assertEquals(200, health.getStatus());
        assertEquals("UP", object(health.getContentAsString()).get("status"));
        assertEquals(200, mvc.perform(get("/actuator/health").header("Host", "another.example"))
                .andReturn().getResponse().getStatus());
    }

    @Test
    void proxyHostIsAcceptedWithSameOriginOnly() throws Exception {
        assertEquals(302, mvc.perform(get("/").header("Host", "xps-homelab")).andReturn().getResponse().getStatus());
        assertEquals(405, mvc.perform(get("/api/preview").header("Host", "xps-homelab")
                .header("Origin", "http://xps-homelab")).andReturn().getResponse().getStatus());
        assertEquals(302, mvc.perform(get("/").header("Host", "xps-homelab:8080")).andReturn().getResponse().getStatus());
    }

    @Test
    void retiredLibraryApiRoutesAreNotExposed() throws Exception {
        MockHttpServletResponse missing = mvc.perform(get("/api/missing").header("Host", "localhost:8080")).andReturn().getResponse();
        assertEquals(404, missing.getStatus());
        assertProblem(missing, 404, "Not found.");

        assertEquals(404, mvc.perform(get("/api/library").header("Host", "localhost:8080")).andReturn().getResponse().getStatus());
        assertEquals(404, mvc.perform(post("/api/library").header("Host", "localhost:8080").with(csrf()))
                .andReturn().getResponse().getStatus());
        assertEquals(404, mvc.perform(post("/api/library/restore").header("Host", "localhost:8080").with(csrf()))
                .andReturn().getResponse().getStatus());
        assertEquals(404, mvc.perform(delete("/api/library/example").header("Host", "localhost:8080").with(csrf()))
                .andReturn().getResponse().getStatus());
        assertEquals(404, mvc.perform(get("/api/audio/example").header("Host", "localhost:8080")).andReturn().getResponse().getStatus());
        assertEquals(404, mvc.perform(get("/api/artwork/example").header("Host", "localhost:8080")).andReturn().getResponse().getStatus());
    }

    @Test
    void typedPreviewBindingKeepsValidationAndJsonErrors() throws Exception {
        MockHttpServletResponse invalidType = mvc.perform(post("/api/preview").header("Host", "localhost:8080")
                .with(csrf().asHeader()).contentType("application/json").content("{\"url\":123}"))
                .andReturn().getResponse();
        assertEquals(400, invalidType.getStatus());
        assertProblem(invalidType, 400, "Enter a YouTube video link (watch, shorts or youtu.be), not a playlist.");
        MockHttpServletResponse blank = mvc.perform(post("/api/preview").header("Host", "localhost:8080")
                .with(csrf().asHeader()).contentType("application/json").content("{\"url\":\"  \"}"))
                .andReturn().getResponse();
        assertEquals(400, blank.getStatus());
        assertProblem(blank, 400, "Enter a YouTube video link (watch, shorts or youtu.be), not a playlist.");
        MockHttpServletResponse malformed = mvc.perform(post("/api/preview").header("Host", "localhost:8080")
                .with(csrf().asHeader()).contentType("application/json").content("{"))
                .andReturn().getResponse();
        assertEquals(400, malformed.getStatus());
        assertProblem(malformed, 400, "Malformed JSON request.");
        MockHttpServletResponse wrongType = mvc.perform(post("/api/preview").header("Host", "localhost:8080")
                .with(csrf().asHeader()).contentType("text/plain").content("{}"))
                .andReturn().getResponse();
        assertProblem(wrongType, 415, "Expected application/json.");
        assertNotNull(wrongType.getHeader("Accept"));
    }

    @Test
    void problemDetailsPreserveDomainErrorsAndMethodHeaders() throws Exception {
        MockHttpServletResponse missingAudio = mvc.perform(get("/library/media/audio/missing")
                .header("Host", "localhost:8080").accept("application/problem+json")).andReturn().getResponse();
        assertProblem(missingAudio, 404, "Audio was not found in the library.");

        MockHttpServletResponse wrongMethod = mvc.perform(get("/api/preview").header("Host", "localhost:8080")
                .accept("application/json")).andReturn().getResponse();
        assertProblem(wrongMethod, 405, "Method not allowed.");
        assertEquals("POST", wrongMethod.getHeader("Allow"));
    }

    @Test
    void bootMapperRetainsApplicationDeserializationSettings() {
        assertFalse(objectMapper.isEnabled(MapperFeature.ALLOW_COERCION_OF_SCALARS));
        assertFalse(objectMapper.isEnabled(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES));
        assertEquals(1, objectMapper.readValue("{\"count\":1,\"extra\":true}", MapperInput.class).count());
    }

    record MapperInput(int count) {}

    private static void assertProblem(MockHttpServletResponse response, int status, String detail) throws Exception {
        assertEquals(status, response.getStatus());
        assertEquals("application/problem+json", response.getContentType());
        assertEquals("no-store", response.getHeader("Cache-Control"));
        var problem = object(response.getContentAsString());
        assertEquals(status, problem.get("status"));
        assertEquals(detail, problem.get("detail"));
        assertFalse(problem.containsKey("error"));
    }
}
