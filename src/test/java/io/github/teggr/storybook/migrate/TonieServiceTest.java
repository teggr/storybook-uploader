package io.github.teggr.storybook.migrate;

import io.github.teggr.storybook.TestStorybookProperties;
import io.github.teggr.storybook.utils.storage.FileStorage;

import static io.github.teggr.storybook.migrate.TestJson.mapper;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.teggr.storybook.tonie.internal.Credentials;
import io.github.teggr.storybook.tonie.internal.TonieService;
import io.github.teggr.storybook.tonie.internal.toniebox.TonieHandler;
import io.github.teggr.storybook.tonie.internal.toniebox.beans.toniebox.*;
import io.github.teggr.storybook.utils.problems.Problem;

import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.List;

class TonieServiceTest {
    @Test void explainsUnexpectedTonieResponseWithoutExposingIt(@TempDir Path root) throws Exception {
        Credentials credentials = new Credentials(new FileStorage(TestStorybookProperties.withData(root)), mapper());
        credentials.save("user", "password");
        TonieService service = new TonieService() {
            @Override public TonieHandler newHandler() {
                return new TonieHandler() {
                    @Override public void login(String username, String password) {}
                    @Override public List<Household> getHouseholds() throws java.io.IOException {
                        throw new com.fasterxml.jackson.core.JsonParseException(null, "sensitive upstream response");
                    }
                    @Override public void disconnect() {}
                };
            }
        };
        service.setCredentials(credentials);
        var error = assertThrows(java.io.IOException.class, service::list);
        assertTrue(error.getMessage().contains("Check your credentials"));
        assertFalse(error.getMessage().contains("sensitive"));
    }
    static Chapter chapter(String name) {
        Chapter c = new Chapter(); c.setId(name); c.setTitle(name); c.setFile(name); return c;
    }
    @ParameterizedTest @ValueSource(ints = {0, 1, 2})
    void insertsWithoutDeletingOrReorderingExistingChapters(int position) {
        Chapter a = chapter("a"), b = chapter("b"), added = chapter("new");
        Chapter[] original = {a, b};
        Chapter[] result = TonieService.insert(original, added, position);
        assertEquals(3, result.length); assertSame(added, result[position]);
        assertSame(a, result[position == 0 ? 1 : 0]);
        assertSame(b, result[position <= 1 ? 2 : 1]);
        assertArrayEquals(new Chapter[]{a, b}, original);
    }
    @Test void rejectsStaleOrderFullToniesUnknownDurationAndOutOfBoundsPosition() {
        CreativeTonie t = new CreativeTonie(); t.setChapters(new Chapter[]{chapter("a")});
        t.setChaptersRemaining(1); t.setSecondsRemaining(60);
        String revision = TonieService.revision(t);
        assertDoesNotThrow(() -> TonieService.validate(t, revision, 1, 30));
        assertThrows(Problem.class, () -> TonieService.validate(t, "stale", 1, 30));
        assertThrows(Problem.class, () -> TonieService.validate(t, revision, 2, 30));
        assertThrows(Problem.class, () -> TonieService.validate(t, revision, 1, 61));
        assertThrows(Problem.class, () -> TonieService.validate(t, revision, 1, Double.NaN));
        t.setChaptersRemaining(0);
        assertThrows(Problem.class, () -> TonieService.validate(t, revision, 1, 30));
    }
    @Test void removesOnlySelectedChapterAndRejectsStaleOrder() {
        CreativeTonie t = new CreativeTonie();
        Chapter a = chapter("a"), b = chapter("b"), c = chapter("c");
        t.setChapters(new Chapter[]{a, b, c});
        String revision = TonieService.revision(t);
        assertArrayEquals(new Chapter[]{a, c}, TonieService.remove(t, revision, 1));
        assertArrayEquals(new Chapter[]{a, b, c}, t.getChapters());
        assertThrows(Problem.class, () -> TonieService.remove(t, "stale", 1));
        assertThrows(Problem.class, () -> TonieService.remove(t, revision, 3));
    }
    @Test void reportsUncertainDeletionWhenCommitOrVerificationFails() {
        CreativeTonie failing = new CreativeTonie() {
            @Override public void commit() throws java.io.IOException { throw new java.io.IOException("connection lost"); }
        };
        failing.setChapters(new Chapter[]{chapter("a"), chapter("b")});
        var error = assertThrows(java.io.IOException.class,
                () -> TonieService.commitRemoval(failing, TonieService.revision(failing), 0, () -> failing));
        assertTrue(error.getMessage().contains("may have succeeded"));
        CreativeTonie success = new CreativeTonie() { @Override public void commit() {} };
        success.setChapters(new Chapter[]{chapter("a"), chapter("b")});
        CreativeTonie inconsistent = new CreativeTonie();
        inconsistent.setChapters(new Chapter[]{chapter("a")});
        assertThrows(java.io.IOException.class,
                () -> TonieService.commitRemoval(success, TonieService.revision(success), 0, () -> inconsistent));
    }
}
