package io.github.teggr.storybook.utils.jobs.internal;

import static org.junit.jupiter.api.Assertions.*;
import io.github.teggr.storybook.StorybookProperties;
import io.github.teggr.storybook.library.Library;
import io.github.teggr.storybook.library.internal.LibraryService;
import io.github.teggr.storybook.utils.jobs.internal.JobStore;
import io.github.teggr.storybook.utils.storage.FileStorage;
import io.github.teggr.storybook.youtube.media.MediaTools;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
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
    void configuredSpringMapperIsUsedForPersistence() throws Exception {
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
            context.refresh();

            var library = context.getBean(Library.class);
            var item = library.publish(Files.writeString(root.resolve("audio.mp3"), "audio"),
                    "Story", 10, "import");
            context.getBean(JobStore.class).saveJob(Map.of("id", "job"));
            assertTrue(Files.readString(root.resolve("records").resolve("audio").resolve(item.id() + ".json")).contains("\n"));
            try (var files = Files.list(root.resolve("jobs"))) {
                assertTrue(Files.readString(files.findFirst().orElseThrow()).contains("\n"));
            }
        }
    }
}
