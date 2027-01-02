package dev.teggr.storybook.server;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LibraryTest {
    @TempDir Path root;
    @Test void persistsOptionalMetadataAndSorting() throws Exception {
        String oldId = UUID.randomUUID().toString();
        String id;
        byte[] image = {(byte) 0xff, (byte) 0xd8, (byte) 0xff};
        try (Library lib = new Library(root)) {
            lib.restore(Files.writeString(lib.staging.resolve("old.mp3"), "old audio"), oldId,
                    "Zebra", 10, "2020-01-01", "import", "", null);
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
    @Test void restoresExportedItemsWithOriginalIdentityAndNeverOverwrites() throws Exception {
        String id = UUID.randomUUID().toString(), plain = UUID.randomUUID().toString();
        byte[] image = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xd9};
        try (Library lib = new Library(root)) {
            var item = lib.restore(Files.writeString(lib.staging.resolve("in.mp3"), "audio"), id, "Story", 12.5,
                    "2020-05-01T10:00:00Z", "https://youtu.be/abc", "Creator", image);
            assertEquals(id, item.id());
            assertEquals(5, item.bytes());
            assertTrue(item.artwork());
            lib.restore(Files.writeString(lib.staging.resolve("plain.mp3"), "more"), plain, "Plain", 1,
                    "2021-01-01T00:00:00Z", "import", "", null);
            assertFalse(lib.get(plain).artwork());
            assertEquals(List.of(plain, id), lib.list("").stream().map(Library.Audio::id).toList());
            var duplicate = assertThrows(Problem.class, () -> lib.restore(
                    Files.writeString(lib.staging.resolve("dup.mp3"), "other"), id, "Other", 1, "2022-01-01T00:00:00Z", "import", "", null));
            assertEquals(409, duplicate.status);
            assertEquals("audio", Files.readString(lib.file(id)));
            assertEquals("Story", lib.get(id).title());
            assertEquals(400, assertThrows(Problem.class, () -> lib.restore(
                    Files.writeString(lib.staging.resolve("bad.mp3"), "x"), UUID.randomUUID().toString(), " ", 1, "2022-01-01T00:00:00Z", "import", "", null)).status);
            assertEquals(400, assertThrows(Problem.class, () -> lib.restore(
                    Files.writeString(lib.staging.resolve("bad2.mp3"), "x"), "../escape", "Title", 1, "2022-01-01T00:00:00Z", "import", "", null)).status);
        }
        try (Library lib = new Library(root)) {
            var item = lib.get(id);
            assertEquals("2020-05-01T10:00:00Z", item.created());
            assertEquals("https://youtu.be/abc", item.source());
            assertEquals("Creator", item.creator());
            assertArrayEquals(image, lib.artwork(id));
        }
    }
    @Test void restoreRemovesItsFileWhenMetadataWriteFails() throws Exception {
        try (Library lib = new Library(root)) {
            Path audio = root.resolve("records").resolve("audio");
            Files.delete(audio);
            Files.writeString(audio, "blocked");
            String id = UUID.randomUUID().toString();
            assertThrows(java.io.IOException.class, () -> lib.restore(
                    Files.writeString(lib.staging.resolve("incoming.mp3"), "audio"), id, "Story", 1, "2020-01-01T00:00:00Z", "import", "", null));
            assertFalse(Files.exists(lib.file(id)));
            Files.delete(audio);
            Files.createDirectory(audio);
            assertTrue(lib.list("").isEmpty());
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
    @Test void completesDeletionInterruptedAfterMetadataCommit() throws Exception {
        String id;
        try (Library lib = new Library(root)) {
            id = lib.publish(Files.writeString(lib.staging.resolve("audio.mp3"), "audio"), "Story", 10, "import").id();
            Files.move(lib.file(id), root.resolve(id + ".deleting"));
            Files.delete(root.resolve("records").resolve("audio").resolve(id + ".json"));
        }
        try (Library lib = new Library(root)) {
            assertTrue(lib.list("").isEmpty());
            assertFalse(Files.exists(root.resolve(id + ".deleting")));
        }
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
        try (Library lib = new Library(root)) {
            Path audio = root.resolve("records").resolve("audio");
            Files.delete(audio);
            Files.writeString(audio, "blocked");
            Path incoming = Files.writeString(lib.staging.resolve("incoming.mp3"), "audio");
            assertThrows(java.io.IOException.class, () -> lib.publish(incoming, "Story", 1, "import"));
            Files.delete(audio);
            Files.createDirectory(audio);
            assertTrue(lib.list("").isEmpty());
            try (var files = Files.list(root)) {
                assertTrue(files.noneMatch(path -> path.toString().endsWith(".mp3")));
            }
        }
    }
    @Test void refusesUnmigratedSqliteWithoutChangingIt() throws Exception {
        Files.writeString(root.resolve("library.db"), "legacy");
        var error = assertThrows(java.io.IOException.class, () -> new Library(root));
        assertTrue(error.getMessage().contains("SqliteToFiles"));
        assertFalse(Files.exists(root.resolve("records")));
        assertEquals("legacy", Files.readString(root.resolve("library.db")));
    }
    @Test void failsOnCorruptRecordInsteadOfHidingIt() throws Exception {
        try (Library lib = new Library(root)) {
            Path record = root.resolve("records").resolve("audio").resolve("bad.json");
            for (String invalid : List.of("null", "{", "{}", "{\"duration\":null}", "{} {}")) {
                Files.writeString(record, invalid);
                assertThrows(FileStore.Failure.class, () -> lib.list(""), invalid);
            }
        }
    }
    @Test void failedJsonWriteCleansUpTemporaryFile() throws Exception {
        FileStore store = new FileStore(root);
        Map<String, Object> job = new LinkedHashMap<>();
        job.put("id", "recursive");
        job.put("self", job);
        assertThrows(FileStore.Failure.class, () -> store.saveJob(job));
        try (var files = Files.list(root.resolve("records").resolve("jobs"))) {
            assertEquals(0, files.count());
        }
    }
    @Test void refusesIncompleteRecordsDirectoryWithoutQuarantiningAudio() throws Exception {
        String id = UUID.randomUUID().toString();
        Files.createDirectory(root.resolve("records"));
        Files.writeString(root.resolve(id + ".mp3"), "audio");
        assertThrows(FileStore.Failure.class, () -> new Library(root));
        assertEquals("audio", Files.readString(root.resolve(id + ".mp3")));
        assertFalse(Files.exists(root.resolve("recovery")));
    }
    @Test void retainsLatestJobOrderAcrossRestarts() throws Exception {
        try (Library lib = new Library(root)) {
            lib.saveJob(new LinkedHashMap<>(Map.of("id", "first", "stage", "COMPLETE")));
            lib.saveJob(new LinkedHashMap<>(Map.of("id", "second", "stage", "COMPLETE")));
            lib.saveJob(new LinkedHashMap<>(Map.of("id", "first", "stage", "COMPLETE")));
        }
        try (Library lib = new Library(root)) {
            assertEquals(List.of("first", "second"), lib.jobs().stream().map(j -> j.get("id")).toList());
        }
    }
}
