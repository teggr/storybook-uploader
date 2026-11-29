package dev.teggr.storybook.server;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LibraryTest {
    @TempDir Path root;
    @Test void upgradesExistingLibraryAndPersistsOptionalMetadataAndSorting() throws Exception {
        String oldId = UUID.randomUUID().toString();
        Files.writeString(root.resolve(oldId + ".mp3"), "old audio");
        try (var db = java.sql.DriverManager.getConnection("jdbc:sqlite:" + root.resolve("library.db"));
             var s = db.createStatement()) {
            s.execute("CREATE TABLE audio (id TEXT PRIMARY KEY,title TEXT NOT NULL,duration REAL NOT NULL,bytes INTEGER NOT NULL,created TEXT NOT NULL,source TEXT NOT NULL)");
            try (var p = db.prepareStatement("INSERT INTO audio VALUES (?, 'Zebra', 10, 9, '2020-01-01', 'import')")) {
                p.setString(1, oldId); p.executeUpdate();
            }
        }
        String id;
        byte[] image = {(byte) 0xff, (byte) 0xd8, (byte) 0xff};
        try (Library lib = new Library(root)) {
            assertEquals("", lib.get(oldId).creator());
            assertFalse(lib.get(oldId).artwork());
            var item = lib.publish(Files.writeString(lib.staging.resolve("new.mp3"), "audio"),
                    "Apple", 20, "youtube", "Creator");
            id = item.id();
            lib.saveArtwork(id, image);
            assertEquals("Apple", lib.list("", "title").get(0).title());
            assertEquals("Apple", lib.list("", "recent").get(0).title());
            assertThrows(Problem.class, () -> lib.list("", "invalid"));
        }
        try (Library lib = new Library(root)) {
            assertEquals("Creator", lib.get(id).creator());
            assertArrayEquals(image, lib.artwork(id));
            lib.delete(id);
            assertThrows(Problem.class, () -> lib.artwork(id));
            assertEquals("Zebra", lib.get(oldId).title());
        }
    }
    @Test void persistsSearchesAndDeletesPublishedAudio() throws Exception {
        String id;
        try (Library lib = new Library(root)) {
            Path file = Files.writeString(lib.staging.resolve("audio.mp3"), "audio");
            var a = lib.publish(file, "Bedtime Story", 10, "import");
            id = a.id();
            assertEquals(1, lib.list("BEDTIME").size());
            assertTrue(lib.list("not found").isEmpty());
            assertTrue(Files.exists(lib.file(id)));
        }
        try (Library lib = new Library(root)) {
            assertEquals("Bedtime Story", lib.get(id).title());
            lib.delete(id);
            assertTrue(lib.list("").isEmpty());
            assertFalse(Files.exists(lib.file(id)));
        }
    }
    @Test void marksUncertainJobsInterruptedAndPreservesAudio() throws Exception {
        try (Library lib = new Library(root)) {
            lib.publish(Files.writeString(lib.staging.resolve("audio.mp3"), "audio"), "Story", 10, "import");
            lib.saveJob(new LinkedHashMap<>(Map.of("id", "job", "stage", "COMMITTING")));
        }
        try (Library lib = new Library(root)) {
            assertEquals("INTERRUPTED", lib.jobs().get(0).get("stage"));
            assertTrue(lib.jobs().get(0).get("error").toString().contains("before retrying"));
            assertEquals(1, lib.list("").size());
        }
    }
    @Test void interruptedLibraryDownloadDoesNotClaimTonieUpload() throws Exception {
        try (Library lib = new Library(root)) {
            lib.saveJob(new LinkedHashMap<>(Map.of("id", "download", "mode", "library", "stage", "DOWNLOADING")));
        }
        try (Library lib = new Library(root)) {
            assertEquals("INTERRUPTED", lib.jobs().get(0).get("stage"));
            assertTrue(lib.jobs().get(0).get("error").toString().contains("library"));
            assertFalse(lib.jobs().get(0).get("error").toString().contains("Tonie"));
        }
    }
    @Test void recoversDeletionInterruptedBeforeMetadataCommit() throws Exception {
        String id;
        try (Library lib = new Library(root)) {
            id = lib.publish(Files.writeString(lib.staging.resolve("audio.mp3"), "audio"), "Story", 10, "import").id();
            Files.move(lib.file(id), root.resolve(id + ".deleting"));
        }
        try (Library lib = new Library(root)) { assertTrue(Files.exists(lib.file(id))); }
    }
    @Test void quarantinesOrphansWithoutLosingTheirBytes() throws Exception {
        String id = UUID.randomUUID().toString();
        Files.writeString(root.resolve(id + ".mp3"), "preserve me");
        try (Library lib = new Library(root)) {
            assertTrue(lib.list("").isEmpty());
            assertEquals("preserve me", Files.readString(root.resolve("recovery").resolve(id + ".mp3")));
        }
    }
    @Test void rejectsClientFilesystemPaths() throws Exception {
        try (Library lib = new Library(root)) {
            assertThrows(Problem.class, () -> lib.file("..\\secrets"));
            assertThrows(Problem.class, () -> lib.file("C:\\secrets"));
        }
    }
    @Test void refusesSecondBackendWithoutInterruptingTheFirstAndReleasesItsLock() throws Exception {
        try (Library lib = new Library(root)) {
            Path working = Files.writeString(lib.staging.resolve("active-download.part"), "working");
            lib.saveJob(new LinkedHashMap<>(Map.of("id", "active", "stage", "DOWNLOADING")));
            var error = assertThrows(java.io.IOException.class, () -> new Library(root));
            assertTrue(error.getMessage().contains("already open"));
            assertTrue(Files.exists(working));
            assertEquals("DOWNLOADING", lib.jobs().get(0).get("stage"));
        }
        try (Library lib = new Library(root)) {
            assertEquals("INTERRUPTED", lib.jobs().get(0).get("stage"));
        }
    }
    @Test void restoresFilesWhenMetadataWritesFail() throws Exception {
        try (Library lib = new Library(root);
             var db = java.sql.DriverManager.getConnection("jdbc:sqlite:" + root.resolve("library.db"));
             var statement = db.createStatement()) {
            statement.execute("CREATE TRIGGER reject_insert BEFORE INSERT ON audio BEGIN SELECT RAISE(FAIL, 'reject insert'); END");
            Path incoming = Files.writeString(lib.staging.resolve("incoming.mp3"), "audio");
            assertThrows(java.io.IOException.class, () -> lib.publish(incoming, "Story", 1, "import"));
            assertTrue(lib.list("").isEmpty());
            try (var files = Files.list(root)) {
                assertTrue(files.noneMatch(path -> path.toString().endsWith(".mp3")));
            }
            statement.execute("DROP TRIGGER reject_insert");
            var item = lib.publish(Files.writeString(lib.staging.resolve("saved.mp3"), "saved"), "Story", 1, "import");
            statement.execute("CREATE TRIGGER reject_delete BEFORE DELETE ON audio BEGIN SELECT RAISE(FAIL, 'reject delete'); END");
            assertThrows(java.io.IOException.class, () -> lib.delete(item.id()));
            assertEquals("saved", Files.readString(lib.file(item.id())));
            assertEquals(item.id(), lib.get(item.id()).id());
        }
    }
}
