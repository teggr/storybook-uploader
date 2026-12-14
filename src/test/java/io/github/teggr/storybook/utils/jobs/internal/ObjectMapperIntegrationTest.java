package io.github.teggr.storybook.utils.jobs.internal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import io.github.teggr.storybook.StorybookProperties;
import io.github.teggr.storybook.library.internal.LibraryService;
import io.github.teggr.storybook.utils.jobs.Jobs;
import io.github.teggr.storybook.utils.jobs.internal.JobStore;
import io.github.teggr.storybook.utils.storage.FileStorage;
import io.github.teggr.storybook.web.RequestBodies;
import io.github.teggr.storybook.youtube.media.MediaTools;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

class ObjectMapperIntegrationTest {
    @TempDir Path root;

    @Test
    void configuredSpringMapperIsUsedForPersistenceAndHttpResponses() throws Exception {
        var mapper = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(
                    new MapPropertySource("test", Map.of("storybook.data", root.toString())));
            context.registerBean(StorybookProperties.class, () -> {
                var properties = new StorybookProperties();
                properties.setData(root.toString());
                return properties;
            });
            context.registerBean(FileStorage.class);
            context.registerBean(ObjectMapper.class, () -> mapper);
            context.registerBean(LibraryService.class);
            context.registerBean(JobStore.class);
            context.registerBean(MediaTools.class);
            context.registerBean(Jobs.class, () -> mock(Jobs.class));
            context.registerBean(RequestBodies.class);
            context.refresh();

            var library = context.getBean(LibraryService.class);
            var item = library.publish(Files.writeString(library.staging.resolve("audio.mp3"), "audio"),
                    "Story", 10, "import");
            context.getBean(JobStore.class).saveJob(Map.of("id", "job"));
            assertTrue(Files.readString(root.resolve("records").resolve("audio").resolve(item.id() + ".json")).contains("\n"));
            try (var files = Files.list(root.resolve("jobs"))) {
                assertTrue(Files.readString(files.findFirst().orElseThrow()).contains("\n"));
            }

            when(context.getBean(Jobs.class).busy()).thenReturn(true);
            var filter = context.getBean(RequestBodies.class);
            var malformedRequest = new MockHttpServletRequest("POST", "/api/jobs");
            malformedRequest.setContentType("application/json");
            malformedRequest.setContent("{} {}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            var malformedResponse = new MockHttpServletResponse();
            filter.doFilter(malformedRequest, malformedResponse, new MockFilterChain());
            assertEquals(400, malformedResponse.getStatus());
            assertTrue(malformedResponse.getContentAsString().contains("\n"));

            var busyRequest = new MockHttpServletRequest("POST", "/api/jobs");
            busyRequest.setContentType("application/json");
            busyRequest.setContent("{}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            var busyResponse = new MockHttpServletResponse();
            filter.doFilter(busyRequest, busyResponse, new MockFilterChain());
            assertEquals(409, busyResponse.getStatus());
            assertTrue(busyResponse.getContentAsString().contains("\n"));
        }
    }
}
