package io.github.teggr.storybook.utils.storage;

import static org.junit.jupiter.api.Assertions.*;

import io.github.teggr.storybook.StorybookProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileStorageTest {
    @TempDir Path temp;

    @Test void createsAndReusesNestedDirectories() throws IOException {
        FileStorage storage = storage(temp.resolve("data").toString());
        Path expected = temp.resolve("data").resolve("component").resolve("nested");

        assertEquals(expected, storage.resolve("component/nested"));
        assertTrue(Files.isDirectory(expected));
        assertEquals(expected, storage.resolve("component/nested"));
    }

    @Test void resolvesRelativeDataAgainstWorkingDirectory() throws IOException {
        Path workingDirectory = Path.of("").toAbsolutePath();
        org.junit.jupiter.api.Assumptions.assumeTrue(workingDirectory.getRoot().equals(temp.getRoot()));
        Path data = temp.resolve("relative-data");
        FileStorage storage = storage(workingDirectory.relativize(data).toString());

        assertEquals(data.resolve("component"), storage.resolve("component"));
        assertTrue(Files.isDirectory(data.resolve("component")));
    }

    @Test void rejectsPathsOutsideTheDataDirectory() {
        FileStorage storage = storage(temp.resolve("data").toString());

        assertThrows(IllegalArgumentException.class, () -> storage.resolve("../outside"));
        assertThrows(IllegalArgumentException.class, () -> storage.resolve(temp.resolve("outside").toString()));
    }

    @Test void propagatesDirectoryCreationFailures() throws IOException {
        Path file = Files.createFile(temp.resolve("file"));
        FileStorage storage = storage(file.toString());

        assertThrows(IOException.class, () -> storage.resolve("component"));
    }

    private static FileStorage storage(String data) {
        StorybookProperties properties = new StorybookProperties();
        properties.setData(data);
        return new FileStorage(properties);
    }
}
