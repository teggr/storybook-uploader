package io.github.teggr.storybook.utils.jobs.internal;

import io.github.teggr.storybook.TestStorybookProperties;

import static io.github.teggr.storybook.migrate.TestJson.mapper;

import static org.junit.jupiter.api.Assertions.*;

import io.github.teggr.storybook.library.internal.LibraryService;
import io.github.teggr.storybook.tonie.internal.TonieService;
import io.github.teggr.storybook.utils.jobs.Job;
import io.github.teggr.storybook.utils.jobs.JobRequest;
import io.github.teggr.storybook.utils.jobs.internal.JobStore;
import io.github.teggr.storybook.utils.jobs.internal.JobsService;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.utils.storage.FileStorage;
import io.github.teggr.storybook.youtube.media.MediaTools;
import io.github.teggr.storybook.youtube.AudioJobs;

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
    @Test void runsAnIndependentJobAndPersistsItsProgress() throws Exception {
            try (LibraryService lib = new LibraryService(TestStorybookProperties.withData(root), mapper())) {
                AudioJobs recovery = new AudioJobs(lib, new MediaTools(mapper()), new FakeTonie());
                try (JobsService jobs = new JobsService(new JobStore(new FileStorage(TestStorybookProperties.withData(root)), mapper()), recovery)) {
                    Job task = new Job() {
                        public void validate() {}
                        public Map<String, Object> metadata() { return Map.of("title", "Generic"); }
                        public void execute(Context context) throws Exception {
                            context.update("WORKING", 50);
                            context.put("result", "done");
                        }
                        public String failureMessage(Exception e, String stage) { return e.getMessage(); }
                    };
                    jobs.start(task);
                    long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                    while (jobs.busy() && System.nanoTime() < end) Thread.sleep(10);
                    assertFalse(jobs.busy());
                    assertEquals("COMPLETE", jobs.list().get(0).get("stage"));
                    assertEquals("done", jobs.list().get(0).get("result"));
                }
            }
        }

    @Test void recoversExistingInterruptedJobRecords() throws Exception {
            try (LibraryService lib = new LibraryService(TestStorybookProperties.withData(root), mapper())) {
                JobStore store = new JobStore(new FileStorage(TestStorybookProperties.withData(root)), mapper());
                store.saveJob(new LinkedHashMap<>(Map.of("id", "old", "mode", "library", "stage", "DOWNLOADING")));
                AudioJobs recovery = new AudioJobs(lib, new MediaTools(mapper()), new FakeTonie());
                try (JobsService jobs = new JobsService(store, recovery)) {
                    Map<String, Object> job = jobs.list().get(0);
                    assertEquals("INTERRUPTED", job.get("stage"));
                    assertTrue(job.get("error").toString().contains("library"));
                    assertFalse(job.get("error").toString().contains("Tonie"));
                }
            }
        }
    @Test void retainsNewDownloadWhenRemoteUploadFails() throws Exception {
        MediaTools fake = new MediaTools(mapper()) {
            @Override public  Preview preview(String url) { return new Preview("abcdefghijk", url, "Saved story", "Author", 30); }
            @Override public  Path download(Preview p, Path dir, Progress progress) throws Exception {
                progress.update("DOWNLOADING", 50);
                return Files.writeString(dir.resolve("audio.mp3"), "fake audio");
            }
            @Override public  double probe(Path file) { return 30; }
            @Override public  byte[] thumbnail(String id) { return new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff}; }
        };
        try (LibraryService lib = new LibraryService(TestStorybookProperties.withData(root), mapper()); Harness jobs = new Harness(lib, fake, new FakeTonie())) {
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
        try (LibraryService lib = new LibraryService(TestStorybookProperties.withData(root), mapper()); Harness jobs = new Harness(lib, new MediaTools(mapper()), fake)) {
            var a = lib.publish(Files.writeString(lib.staging.resolve("audio.mp3"), "audio"), "Story", 30, "import");
            jobs.start(request(a.id())); assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertEquals(409, assertThrows(Problem.class, () -> jobs.start(request(a.id()))).status);
            release.countDown(); await(jobs);
            assertEquals("COMPLETE", jobs.list().get(0).get("stage"));
            assertEquals(1, lib.list("").size());
        }
    }
    @Test void downloadsToLibraryWithoutConnectingToTonieAndReportsMissingArtwork() throws Exception {
        MediaTools media = new MediaTools(mapper()) {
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
        try (LibraryService lib = new LibraryService(TestStorybookProperties.withData(root), mapper()); Harness jobs = new Harness(lib, media, unavailable)) {
            jobs.start(new JobRequest("https://youtu.be/abcdefghijk", null, "library", "Video", null, null, null));
            await(jobs);
            assertEquals("COMPLETE", jobs.list().get(0).get("stage"));
            assertTrue(jobs.list().get(0).get("warning").toString().contains("fallback"));
            assertEquals("Author", lib.list("").get(0).creator());
            assertFalse(lib.list("").get(0).artwork());
        }
    }
    @Test void artworkWarningSurvivesUploadFailureAndReconnect() throws Exception {
        MediaTools media = new MediaTools(mapper()) {
            @Override public Preview preview(String url) { return new Preview("abcdefghijk", url, "Video", "Author", 30); }
            @Override public Path download(Preview p, Path dir, Progress progress) throws Exception {
                return Files.writeString(dir.resolve("audio.mp3"), "audio");
            }
            @Override public double probe(Path file) { return 30; }
            @Override public byte[] thumbnail(String id) throws IOException { throw new IOException("unavailable"); }
        };
        try (LibraryService lib = new LibraryService(TestStorybookProperties.withData(root), mapper()); Harness jobs = new Harness(lib, media, new FakeTonie())) {
            jobs.start(videoRequest()); await(jobs);
            assertEquals("FAILED", jobs.list().get(0).get("stage"));
            assertTrue(jobs.list().get(0).get("warning").toString().contains("fallback"));
            assertTrue(jobs.list().get(0).get("error").toString().contains("before retrying"));
        }
        try (LibraryService lib = new LibraryService(TestStorybookProperties.withData(root), mapper()); Harness jobs = new Harness(lib, media, new FakeTonie())) {
            assertTrue(jobs.list().get(0).get("warning").toString().contains("fallback"));
            assertEquals("FAILED", jobs.list().get(0).get("stage"));
        }
    }
    @Test void storageFailureDoesNotExposeFilesystemDetailsInJobStatus() throws Exception {
        MediaTools media = new MediaTools(mapper()) {
            @Override public Preview preview(String url) { return new Preview("abcdefghijk", url, "Video", "Author", 30); }
            @Override public  Path download(Preview p, Path dir, Progress progress) throws Exception {
                return Files.writeString(dir.resolve("audio.mp3"), "audio");
            }
            @Override public  double probe(Path file) { return 30; }
        };
        try (LibraryService lib = new LibraryService(TestStorybookProperties.withData(root), mapper()); Harness jobs = new Harness(lib, media, new FakeTonie())) {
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
        try (LibraryService lib = new LibraryService(TestStorybookProperties.withData(root), mapper()); Harness jobs = new Harness(lib, new MediaTools(mapper()), tonies)) {
            var item = lib.publish(Files.writeString(lib.staging.resolve("audio.mp3"), "audio"), "Story", 30, "import");
            jobs.start(request(item.id()));
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            jobs.close();
            assertTrue(stopped.await(5, TimeUnit.SECONDS));
            assertFalse(jobs.busy());
            assertEquals("FAILED", jobs.list().get(0).get("stage"));
        }
    }
    static void await(Harness jobs) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (jobs.busy() && System.nanoTime() < end) Thread.sleep(10);
        assertFalse(jobs.busy(), "Job did not finish");
    }

    static final class Harness implements AutoCloseable {
        private final AudioJobs audioJobs;
        private final JobsService jobs;

        Harness(LibraryService library, MediaTools media, TonieService tonies) throws Exception {
            audioJobs = new AudioJobs(library, media, tonies);
            jobs = new JobsService(new JobStore(new FileStorage(TestStorybookProperties.withData(library.root)), mapper()), audioJobs);
        }

        void start(JobRequest request) throws Exception { jobs.start(audioJobs.create(request)); }
        boolean busy() { return jobs.busy(); }
        List<Map<String, Object>> list() throws Exception { return jobs.list(); }
        @Override public void close() { jobs.close(); }
    }
}
