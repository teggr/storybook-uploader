package dev.teggr.storybook.server;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JobsTest {
    @TempDir Path root;
    static Map<String, Object> request(String audioId) {
        return new LinkedHashMap<>(Map.of("audioId", audioId, "title", "New story", "tonie", "test",
                "revision", "revision", "position", 0));
    }
    static class FakeTonie extends TonieService {
        @Override Map<String, Object> destination(String key) {
            return Map.of("revision", "revision", "slots", 2, "remaining", 120, "chapters", List.of());
        }
        @Override void upload(String key, String revision, int position, String title, Path file,
                              double duration, MediaTools.Progress progress) throws Exception {
            progress.update("COMMITTING", -1);
            throw new IOException("Test connection failed");
        }
    }
    @Test void retainsNewDownloadWhenRemoteUploadFails() throws Exception {
        MediaTools fake = new MediaTools() {
            @Override Preview preview(String url) { return new Preview("abcdefghijk", url, "Saved story", "Author", 30); }
            @Override Path download(Preview p, Path dir, Progress progress) throws Exception {
                progress.update("DOWNLOADING", 50);
                return Files.writeString(dir.resolve("audio.mp3"), "fake audio");
            }
            @Override double probe(Path file) { return 30; }
            @Override byte[] thumbnail(String id) { return new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff}; }
        };
        try (Library lib = new Library(root); Jobs jobs = new Jobs(lib, fake, new FakeTonie())) {
            Map<String, Object> request = request("");
            request.put("url", "https://youtu.be/abcdefghijk"); request.remove("audioId");
            jobs.start(request);
            await(jobs);
            assertEquals(1, lib.list("").size());
            assertEquals("Author", lib.list("").get(0).creator());
            assertTrue(lib.list("").get(0).artwork());
            assertEquals("FAILED", jobs.list().get(0).get("stage"));
            assertTrue(jobs.list().get(0).get("error").toString().contains("before retrying"));
            assertFalse(jobs.list().get(0).get("audioId").toString().isBlank());
        }
    }
    @Test void preventsConcurrentSubmissionAndSkipsDownloadingLibraryAudio() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        TonieService fake = new FakeTonie() {
            @Override void upload(String key, String revision, int position, String title, Path file,
                                  double duration, MediaTools.Progress progress) throws Exception {
                entered.countDown(); release.await(5, TimeUnit.SECONDS);
            }
        };
        try (Library lib = new Library(root); Jobs jobs = new Jobs(lib, new MediaTools(), fake)) {
            var a = lib.publish(Files.writeString(lib.staging.resolve("audio.mp3"), "audio"), "Story", 30, "import");
            jobs.start(request(a.id())); assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertEquals(409, assertThrows(Problem.class, () -> jobs.start(request(a.id()))).status);
            release.countDown(); await(jobs);
            assertEquals("COMPLETE", jobs.list().get(0).get("stage"));
            assertEquals(1, lib.list("").size());
        }
    }
    @Test void downloadsToLibraryWithoutConnectingToTonieAndReportsMissingArtwork() throws Exception {
        MediaTools media = new MediaTools() {
            @Override Preview preview(String url) { return new Preview("abcdefghijk", url, "Video", "Author", 30); }
            @Override Path download(Preview p, Path dir, Progress progress) throws Exception {
                return Files.writeString(dir.resolve("audio.mp3"), "audio");
            }
            @Override double probe(Path file) { return 30; }
            @Override byte[] thumbnail(String id) throws IOException { throw new IOException("unavailable"); }
        };
        TonieService unavailable = new TonieService() {
            @Override Map<String, Object> destination(String key) { fail("Should not connect to Tonie"); return null; }
        };
        try (Library lib = new Library(root); Jobs jobs = new Jobs(lib, media, unavailable)) {
            jobs.start(Map.of("mode", "library", "url", "https://youtu.be/abcdefghijk", "title", "Video"));
            await(jobs);
            assertEquals("COMPLETE", jobs.list().get(0).get("stage"));
            assertTrue(jobs.list().get(0).get("warning").toString().contains("fallback"));
            assertEquals("Author", lib.list("").get(0).creator());
            assertFalse(lib.list("").get(0).artwork());
        }
    }
    @Test void artworkWarningSurvivesUploadFailureAndReconnect() throws Exception {
        MediaTools media = new MediaTools() {
            @Override Preview preview(String url) { return new Preview("abcdefghijk", url, "Video", "Author", 30); }
            @Override Path download(Preview p, Path dir, Progress progress) throws Exception {
                return Files.writeString(dir.resolve("audio.mp3"), "audio");
            }
            @Override double probe(Path file) { return 30; }
            @Override byte[] thumbnail(String id) throws IOException { throw new IOException("unavailable"); }
        };
        try (Library lib = new Library(root); Jobs jobs = new Jobs(lib, media, new FakeTonie())) {
            Map<String, Object> request = request("");
            request.put("url", "https://youtu.be/abcdefghijk"); request.remove("audioId");
            jobs.start(request); await(jobs);
            assertEquals("FAILED", jobs.list().get(0).get("stage"));
            assertTrue(jobs.list().get(0).get("warning").toString().contains("fallback"));
            assertTrue(jobs.list().get(0).get("error").toString().contains("before retrying"));
        }
        try (Library lib = new Library(root); Jobs jobs = new Jobs(lib, media, new FakeTonie())) {
            assertTrue(jobs.list().get(0).get("warning").toString().contains("fallback"));
            assertEquals("FAILED", jobs.list().get(0).get("stage"));
        }
    }
    static void await(Jobs jobs) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (jobs.busy() && System.nanoTime() < end) Thread.sleep(10);
        assertFalse(jobs.busy(), "Job did not finish");
    }
}
