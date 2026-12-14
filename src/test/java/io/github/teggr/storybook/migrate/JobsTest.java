package io.github.teggr.storybook.migrate;

import static org.junit.jupiter.api.Assertions.*;

import io.github.teggr.storybook.jobs.internal.JobsService;
import io.github.teggr.storybook.library.internal.LibraryService;
import io.github.teggr.storybook.migrate.Problem;
import io.github.teggr.storybook.migrate.ApiContracts.JobRequest;
import io.github.teggr.storybook.tonie.internal.TonieService;
import io.github.teggr.storybook.youtube.media.MediaTools;

import java.nio.file.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JobsTest {
    @TempDir Path root;
    static JobRequest request(String audioId) {
        return new JobRequest(null, audioId, null, "New story", "test", "revision", 0);
    }
    static JobRequest videoRequest() {
        return new JobRequest("https://youtu.be/abcdefghijk", null, null, "New story", "test", "revision", 0);
    }
    static class FakeTonie extends TonieService {
        @Override public  Map<String, Object> destination(String key) {
            return Map.of("revision", "revision", "slots", 2, "remaining", 120, "chapters", List.of());
        }
        @Override public  void upload(String key, String revision, int position, String title, Path file,
                              double duration, MediaTools.Progress progress) throws Exception {
            progress.update("COMMITTING", -1);
            throw new IOException("Test connection failed");
        }
    }
    @Test void retainsNewDownloadWhenRemoteUploadFails() throws Exception {
        MediaTools fake = new MediaTools() {
            @Override public  Preview preview(String url) { return new Preview("abcdefghijk", url, "Saved story", "Author", 30); }
            @Override public  Path download(Preview p, Path dir, Progress progress) throws Exception {
                progress.update("DOWNLOADING", 50);
                return Files.writeString(dir.resolve("audio.mp3"), "fake audio");
            }
            @Override public  double probe(Path file) { return 30; }
            @Override public  byte[] thumbnail(String id) { return new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff}; }
        };
        try (LibraryService lib = new LibraryService(root); JobsService jobs = new JobsService(lib, fake, new FakeTonie())) {
            jobs.start(videoRequest());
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
            @Override public void upload(String key, String revision, int position, String title, Path file,
                                  double duration, MediaTools.Progress progress) throws Exception {
                entered.countDown(); release.await(5, TimeUnit.SECONDS);
            }
        };
        try (LibraryService lib = new LibraryService(root); JobsService jobs = new JobsService(lib, new MediaTools(), fake)) {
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
            @Override public Preview preview(String url) { return new Preview("abcdefghijk", url, "Video", "Author", 30); }
            @Override public Path download(Preview p, Path dir, Progress progress) throws Exception {
                return Files.writeString(dir.resolve("audio.mp3"), "audio");
            }
            @Override public double probe(Path file) { return 30; }
            @Override public byte[] thumbnail(String id) throws IOException { throw new IOException("unavailable"); }
        };
        TonieService unavailable = new TonieService() {
            @Override public Map<String, Object> destination(String key) { fail("Should not connect to Tonie"); return null; }
        };
        try (LibraryService lib = new LibraryService(root); JobsService jobs = new JobsService(lib, media, unavailable)) {
            jobs.start(new JobRequest("https://youtu.be/abcdefghijk", null, "library", "Video", null, null, null));
            await(jobs);
            assertEquals("COMPLETE", jobs.list().get(0).get("stage"));
            assertTrue(jobs.list().get(0).get("warning").toString().contains("fallback"));
            assertEquals("Author", lib.list("").get(0).creator());
            assertFalse(lib.list("").get(0).artwork());
        }
    }
    @Test void artworkWarningSurvivesUploadFailureAndReconnect() throws Exception {
        MediaTools media = new MediaTools() {
            @Override public Preview preview(String url) { return new Preview("abcdefghijk", url, "Video", "Author", 30); }
            @Override public Path download(Preview p, Path dir, Progress progress) throws Exception {
                return Files.writeString(dir.resolve("audio.mp3"), "audio");
            }
            @Override public double probe(Path file) { return 30; }
            @Override public byte[] thumbnail(String id) throws IOException { throw new IOException("unavailable"); }
        };
        try (LibraryService lib = new LibraryService(root); JobsService jobs = new JobsService(lib, media, new FakeTonie())) {
            jobs.start(videoRequest()); await(jobs);
            assertEquals("FAILED", jobs.list().get(0).get("stage"));
            assertTrue(jobs.list().get(0).get("warning").toString().contains("fallback"));
            assertTrue(jobs.list().get(0).get("error").toString().contains("before retrying"));
        }
        try (LibraryService lib = new LibraryService(root); JobsService jobs = new JobsService(lib, media, new FakeTonie())) {
            assertTrue(jobs.list().get(0).get("warning").toString().contains("fallback"));
            assertEquals("FAILED", jobs.list().get(0).get("stage"));
        }
    }
    @Test void storageFailureDoesNotExposeFilesystemDetailsInJobStatus() throws Exception {
        MediaTools media = new MediaTools() {
            @Override public Preview preview(String url) { return new Preview("abcdefghijk", url, "Video", "Author", 30); }
            @Override public  Path download(Preview p, Path dir, Progress progress) throws Exception {
                return Files.writeString(dir.resolve("audio.mp3"), "audio");
            }
            @Override public  double probe(Path file) { return 30; }
        };
        try (LibraryService lib = new LibraryService(root); JobsService jobs = new JobsService(lib, media, new FakeTonie())) {
            Path audio = root.resolve("records").resolve("audio");
            Files.delete(audio);
            Files.writeString(audio, "blocked");
            jobs.start(new JobRequest("https://youtu.be/abcdefghijk", null, "library", "Video", null, null, null));
            await(jobs);
            assertEquals("FAILED", jobs.list().get(0).get("stage"));
            assertEquals("The operation failed. Check the backend log.", jobs.list().get(0).get("error"));
        }
    }
    @Test void shutdownInterruptsAnActiveWorkerBeforeTheLibraryCloses() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), stopped = new CountDownLatch(1);
        TonieService tonies = new FakeTonie() {
            @Override public void upload(String key, String revision, int position, String title, Path file,
                                  double duration, MediaTools.Progress progress) throws Exception {
                entered.countDown();
                try { new CountDownLatch(1).await(); }
                finally { stopped.countDown(); }
            }
        };
        try (LibraryService lib = new LibraryService(root); JobsService jobs = new JobsService(lib, new MediaTools(), tonies)) {
            var item = lib.publish(Files.writeString(lib.staging.resolve("audio.mp3"), "audio"), "Story", 30, "import");
            jobs.start(request(item.id()));
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            jobs.close();
            assertTrue(stopped.await(5, TimeUnit.SECONDS));
            assertFalse(jobs.busy());
            assertEquals("FAILED", lib.jobs().get(0).get("stage"));
        }
    }
    static void await(JobsService jobs) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (jobs.busy() && System.nanoTime() < end) Thread.sleep(10);
        assertFalse(jobs.busy(), "Job did not finish");
    }
}
