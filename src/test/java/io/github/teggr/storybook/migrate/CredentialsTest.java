package io.github.teggr.storybook.migrate;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.teggr.storybook.migrate.Credentials;
import io.github.teggr.storybook.migrate.Problem;

class CredentialsTest {
    @TempDir Path root;
    @Test void savesAndReplacesCredentialsAcrossRestarts() throws Exception {
        Credentials store = new Credentials(root);
        assertFalse(store.configured());
        assertThrows(Problem.class, store::get);
        store.save(" user ", "first password");
        assertEquals(new Credentials.Account("user", "first password"), new Credentials(root).get());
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
        assertThrows(java.io.IOException.class, () -> new Credentials(root).get());
    }
}
