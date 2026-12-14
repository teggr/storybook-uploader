package io.github.teggr.storybook.migrate;

import io.github.teggr.storybook.StorybookProperties;

import static io.github.teggr.storybook.migrate.TestJson.mapper;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.teggr.storybook.tonie.internal.Credentials;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.utils.storage.FileStorage;

class CredentialsTest {
    @TempDir Path root;
    @Test void savesAndReplacesCredentialsAcrossRestarts() throws Exception {
        Credentials store = new Credentials(storage(root), mapper());
        assertFalse(store.configured());
        assertThrows(Problem.class, store::get);
        store.save(" user ", "first password");
        assertEquals(new Credentials.Account("user", "first password"), new Credentials(storage(root), mapper()).get());
        store.save("other", "second password");
        assertEquals(new Credentials.Account("other", "second password"), store.get());
        if (Files.getFileStore(root).supportsFileAttributeView("posix"))
            assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                    Files.getPosixFilePermissions(root.resolve("tonie-credentials.json")));
        assertThrows(Problem.class, () -> store.save("", "secret"));
        assertEquals("second password", store.get().password());
    }
    @Test void corruptFileIsReported() throws Exception {
        Files.writeString(root.resolve("tonie-credentials.json"), "not json");
        assertThrows(java.io.IOException.class, () -> new Credentials(storage(root), mapper()).get());
    }

    @Test void createsMissingDataRootBeforeSaving() throws Exception {
        Path data = root.resolve("missing").resolve("data");
        Credentials store = new Credentials(storage(data), mapper());
        store.save("user", "password");
        assertTrue(Files.isRegularFile(data.resolve("tonie-credentials.json")));
        assertEquals(new Credentials.Account("user", "password"), store.get());
    }

    private static FileStorage storage(Path data) {
        StorybookProperties properties = new StorybookProperties();
        properties.setData(data.toString());
        return new FileStorage(properties);
    }
}
