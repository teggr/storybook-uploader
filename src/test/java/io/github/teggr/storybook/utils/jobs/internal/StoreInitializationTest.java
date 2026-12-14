package io.github.teggr.storybook.utils.jobs.internal;

import static io.github.teggr.storybook.migrate.TestJson.mapper;
import static org.junit.jupiter.api.Assertions.*;

import io.github.teggr.storybook.StorybookProperties;
import io.github.teggr.storybook.library.internal.FileStore;
import io.github.teggr.storybook.library.internal.LibraryService;
import io.github.teggr.storybook.utils.jobs.internal.JobStore;
import io.github.teggr.storybook.utils.storage.FileStorage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StoreInitializationTest {
    @TempDir Path temp;

    @Test void initializesAndPersistsWhenJobsStartFirst() throws Exception {
        StorybookProperties properties = properties(temp.resolve("missing").resolve("data"));
        JobStore jobs = new JobStore(new FileStorage(properties), mapper());
        jobs.saveJob(Map.of("id", "job", "stage", "COMPLETE"));

        try (LibraryService library = new LibraryService(properties, mapper())) {
            assertTrue(library.list("").isEmpty());
            assertEquals("job", jobs.jobs().get(0).job().get("id"));
        }
        assertTrue(Files.isDirectory(properties.dataDirectory().resolve("records").resolve("audio")));
    }

    @Test void initializesWhenLibraryStartsFirst() throws Exception {
        StorybookProperties properties = properties(temp.resolve("data"));
        try (LibraryService library = new LibraryService(properties, mapper())) {
            JobStore jobs = new JobStore(new FileStorage(properties), mapper());
            jobs.saveJob(Map.of("id", "job"));
            assertEquals("job", jobs.jobs().get(0).job().get("id"));
        }
    }

    @Test void createsMissingDirectoriesAndPreservesUnindexedAudio() throws Exception {
        StorybookProperties properties = properties(temp.resolve("data"));
        Path records = Files.createDirectories(properties.dataDirectory().resolve("records"));
        String fileName = UUID.randomUUID() + ".mp3";
        Files.writeString(properties.dataDirectory().resolve(fileName), "audio");

        JobStore jobs = new JobStore(new FileStorage(properties), mapper());
        assertTrue(jobs.jobs().isEmpty());
        assertTrue(Files.isDirectory(properties.dataDirectory().resolve("jobs")));
        assertFalse(Files.exists(records.resolve("audio")));
        try (LibraryService library = new LibraryService(properties, mapper())) {
            assertTrue(library.list("").isEmpty());
        }
        assertTrue(Files.isDirectory(records.resolve("audio")));
        assertEquals("audio", Files.readString(properties.dataDirectory().resolve("recovery").resolve(fileName)));
    }

    @Test void reportsWhenStoreDirectoriesCannotBeCreated() throws Exception {
        StorybookProperties properties = properties(temp.resolve("data"));
        Path records = Files.createDirectories(properties.dataDirectory().resolve("records"));
        Files.createFile(properties.dataDirectory().resolve("jobs"));
        Files.createFile(records.resolve("audio"));

        assertThrows(JobStore.Failure.class, () -> new JobStore(new FileStorage(properties), mapper()));
        assertThrows(FileStore.Failure.class, () -> new LibraryService(properties, mapper()));
    }

    private static StorybookProperties properties(Path data) {
        StorybookProperties properties = new StorybookProperties();
        properties.setData(data.toString());
        return properties;
    }
}
