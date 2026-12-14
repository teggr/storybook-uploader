package io.github.teggr.storybook.utils.jobs.internal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import io.github.teggr.storybook.StorybookProperties;
import io.github.teggr.storybook.library.internal.LibraryService;
import io.github.teggr.storybook.tonie.internal.Credentials;
import io.github.teggr.storybook.utils.jobs.Jobs;
import io.github.teggr.storybook.utils.jobs.internal.JobStore;
import io.github.teggr.storybook.utils.storage.FileStorage;
import io.github.teggr.storybook.web.ConfigController;
import io.github.teggr.storybook.web.Errors;
import io.github.teggr.storybook.web.RequestBodies;
import io.github.teggr.storybook.youtube.media.MediaTools;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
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
            context.registerBean(Credentials.class);
            context.registerBean(MediaTools.class);
            context.registerBean(Jobs.class, () -> mock(Jobs.class));
            context.registerBean(RequestBodies.class);
            context.registerBean(ConfigController.class);
            context.refresh();

            var library = context.getBean(LibraryService.class);
            var item = library.publish(Files.writeString(library.staging.resolve("audio.mp3"), "audio"),
                    "Story", 10, "import");
            context.getBean(JobStore.class).saveJob(Map.of("id", "job"));
            context.getBean(Credentials.class).save("user", "password");
            assertTrue(Files.readString(root.resolve("records").resolve("audio").resolve(item.id() + ".json")).contains("\n"));
            try (var files = Files.list(root.resolve("jobs"))) {
                assertTrue(Files.readString(files.findFirst().orElseThrow()).contains("\n"));
            }
            assertTrue(Files.readString(root.resolve("tonie-credentials.json")).contains("\n"));

            var mvc = MockMvcBuilders.standaloneSetup(context.getBean(ConfigController.class))
                    .setControllerAdvice(new Errors())
                    .setMessageConverters(new JacksonJsonHttpMessageConverter(mapper))
                    .addFilters(context.getBean(RequestBodies.class)).build();
            var response = mvc.perform(post("/api/credentials").contentType("application/json")
                    .content("{\"username\":\"user\",\"password\":\"password\"}")).andReturn().getResponse();
            assertEquals(200, response.getStatus());
            assertTrue(response.getContentAsString().contains("\n"));

            var rejected = mvc.perform(post("/api/credentials").contentType("text/plain")
                    .content("{}")).andReturn().getResponse();
            assertEquals(415, rejected.getStatus());
            assertTrue(rejected.getContentAsString().contains("\n"));

            when(context.getBean(Jobs.class).busy()).thenReturn(true);
            var malformed = mvc.perform(post("/api/jobs").contentType("application/json")
                    .content("{} {}")).andReturn().getResponse();
            assertEquals(400, malformed.getStatus());
            var busy = mvc.perform(post("/api/jobs").contentType("application/json")
                    .content("{}")).andReturn().getResponse();
            assertEquals(409, busy.getStatus());
        }
    }
}
