package io.github.teggr.storybook.utils.jobs.internal;

import io.github.teggr.storybook.TestStorybookProperties;
import io.github.teggr.storybook.AudioJobRecovery;

import static io.github.teggr.storybook.migrate.TestJson.mapper;

import static org.junit.jupiter.api.Assertions.*;

import io.github.teggr.storybook.library.Library;
import io.github.teggr.storybook.library.internal.LibraryService;
import io.github.teggr.storybook.tonie.Tonies;
import io.github.teggr.storybook.tonie.TonieJobs;
import io.github.teggr.storybook.utils.jobs.Job;
import io.github.teggr.storybook.utils.jobs.JobRequest;
import io.github.teggr.storybook.utils.media.Mp3Audio;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.utils.storage.FileStorage;
import io.github.teggr.storybook.youtube.media.MediaTools;
import io.github.teggr.storybook.youtube.YouTubeJobs;

import java.nio.file.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JobsTest {
    @TempDir Path root;
    static JobRequest request(String audioId) {
        return new JobRequest(null, audioId, null, "New story", "test", "revision", 0);
    }
    static JobRequest videoRequest() {
        return new JobRequest("https://youtu.be/abcdefghijk", null, "library", "New story", "", "", 0);
    }
    static class FakeTonie implements Tonies {
        @Override public List<Map<String, Object>> list() { return List.of(); }
        @Override public  Map<String, Object> destination(String key) {
            return Map.of("revision", "revision", "slots", 2, "remaining", 120, "chapters", List.of());
        }
        @Override public void checkCapacity(String key, String revision, int position, double duration) {}
        @Override public Map<String, Object> deleteChapter(String key, String revision, int index) { return Map.of(); }
        @Override public  void upload(String key, String revision, int position, String title, Path file,
                              double duration, Tonies.Progress progress) throws Exception {
            progress.update("COMMITTING", -1);
            throw new IOException("Test connection failed");
        }
    }
    @Test void runsAnIndependentJobAndPersistsItsProgress() throws Exception {
            try (LibraryService lib = new LibraryService(TestStorybookProperties.withData(root), mapper())) {
                try (JobsService jobs = new JobsService(new JobStore(new FileStorage(TestStorybookProperties.withData(root)), mapper()), new AudioJobRecovery())) {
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
                try (JobsService jobs = new JobsService(store, new AudioJobRecovery())) {
                    Map<String, Object> job = jobs.list().get(0);
                    assertEquals("INTERRUPTED", job.get("stage"));
                    assertTrue(job.get("error").toString().contains("library"));
                    assertFalse(job.get("error").toString().contains("Tonie"));
                }
            }
        }
    @Test void recoversInterruptedTonieUploadsWithRemoteWarning() throws Exception {
        JobStore store = new JobStore(new FileStorage(TestStorybookProperties.withData(root)), mapper());
        store.saveJob(new LinkedHashMap<>(Map.of("id", "old-upload", "mode", "upload", "stage", "COMMITTING")));
        try (JobsService jobs = new JobsService(store, new AudioJobRecovery())) {
            Map<String, Object> job = jobs.list().get(0);
            assertEquals("INTERRUPTED", job.get("stage"));
            assertTrue(job.get("error").toString().contains("Tonie"));
            assertTrue(job.get("error").toString().contains("may have completed"));
        }
    }
    @Test void retainsNewDownloadWhenRemoteUploadFails() throws Exception {
        MediaTools fake = new MediaTools(mapper()) {
            @Override public  Preview preview(String url) { return new Preview("abcdefghijk", url, "Saved story", "Author", 30); }
            @Override public  Path download(Preview p, Path dir, BiConsumer<String, Integer> progress) throws Exception {
                progress.accept("DOWNLOADING", 50);
                return Files.writeString(dir.resolve("audio.mp3"), "fake audio");
            }
            @Override public  byte[] thumbnail(String id) { return new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff}; }
        };
        try (LibraryService lib = new LibraryService(TestStorybookProperties.withData(root), mapper()); Harness jobs = new Harness(lib, root, fake, new FakeTonie())) {
            jobs.start(videoRequest());
            await(jobs);
            assertEquals(1, lib.list("").size());
            assertEquals("Author", lib.list("").get(0).creator());
            assertTrue(lib.list("").get(0).artwork());
            assertEquals("COMPLETE", jobs.list().get(0).get("stage"));
            jobs.start(request(lib.list("").get(0).id()));
            await(jobs);
            assertEquals("FAILED", jobs.list().get(0).get("stage"));
            assertTrue(jobs.list().get(0).get("error").toString().contains("before retrying"));
            assertFalse(jobs.list().get(0).get("audioId").toString().isBlank());
        }
    }
    @Test void preventsConcurrentSubmissionAndSkipsDownloadingLibraryAudio() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        Tonies fake = new FakeTonie() {
            @Override public void upload(String key, String revision, int position, String title, Path file,
                                  double duration, Tonies.Progress progress) throws Exception {
                entered.countDown(); release.await(5, TimeUnit.SECONDS);
            }
        };
        try (LibraryService lib = new LibraryService(TestStorybookProperties.withData(root), mapper()); Harness jobs = new Harness(lib, root, new MediaTools(mapper()), fake)) {
            var a = lib.publish(Files.writeString(root.resolve("audio.mp3"), "audio"), "Story", 30, "import");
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
            @Override public Path download(Preview p, Path dir, BiConsumer<String, Integer> progress) throws Exception {
                return Files.writeString(dir.resolve("audio.mp3"), "audio");
            }
            @Override public byte[] thumbnail(String id) throws IOException { throw new IOException("unavailable"); }
        };
        Tonies unavailable = new FakeTonie() {
            @Override public Map<String, Object> destination(String key) { fail("Should not connect to Tonie"); return null; }
        };
        try (LibraryService lib = new LibraryService(TestStorybookProperties.withData(root), mapper()); Harness jobs = new Harness(lib, root, media, unavailable)) {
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
            @Override public Path download(Preview p, Path dir, BiConsumer<String, Integer> progress) throws Exception {
                return Files.writeString(dir.resolve("audio.mp3"), "audio");
            }
            @Override public byte[] thumbnail(String id) throws IOException { throw new IOException("unavailable"); }
        };
        try (LibraryService lib = new LibraryService(TestStorybookProperties.withData(root), mapper()); Harness jobs = new Harness(lib, root, media, new FakeTonie())) {
            jobs.start(videoRequest()); await(jobs);
            assertEquals("COMPLETE", jobs.list().get(0).get("stage"));
            assertTrue(jobs.list().get(0).get("warning").toString().contains("fallback"));
            jobs.start(request(lib.list("").get(0).id())); await(jobs);
            assertEquals("FAILED", jobs.list().get(0).get("stage"));
            assertTrue(jobs.list().get(0).get("error").toString().contains("before retrying"));
            assertTrue(jobs.list().stream().anyMatch(job -> Objects.toString(job.get("warning"), "").contains("fallback")));
        }
        try (LibraryService lib = new LibraryService(TestStorybookProperties.withData(root), mapper()); Harness jobs = new Harness(lib, root, media, new FakeTonie())) {
            assertTrue(jobs.list().stream().anyMatch(job -> Objects.toString(job.get("warning"), "").contains("fallback")));
            assertEquals("FAILED", jobs.list().get(0).get("stage"));
        }
    }
    @Test void rejectsDirectVideoUploads() throws Exception {
        try (LibraryService lib = new LibraryService(TestStorybookProperties.withData(root), mapper());
             Harness jobs = new Harness(lib, root, new MediaTools(mapper()), new FakeTonie())) {
            JobRequest direct = new JobRequest("https://youtu.be/abcdefghijk", null, "upload",
                    "Video", "test", "revision", 0);
            assertEquals(400, assertThrows(Problem.class, () -> jobs.start(direct)).status);
            assertEquals(400, assertThrows(Problem.class, () -> jobs.youtubeJobs.create(direct).validate()).status);
        }
    }
    @Test void storageFailureDoesNotExposeFilesystemDetailsInJobStatus() throws Exception {
        MediaTools media = new MediaTools(mapper()) {
            @Override public Preview preview(String url) { return new Preview("abcdefghijk", url, "Video", "Author", 30); }
            @Override public  Path download(Preview p, Path dir, BiConsumer<String, Integer> progress) throws Exception {
                return Files.writeString(dir.resolve("audio.mp3"), "audio");
            }
        };
        try (LibraryService lib = new LibraryService(TestStorybookProperties.withData(root), mapper()); Harness jobs = new Harness(lib, root, media, new FakeTonie())) {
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
        Tonies tonies = new FakeTonie() {
            @Override public void upload(String key, String revision, int position, String title, Path file,
                                  double duration, Tonies.Progress progress) throws Exception {
                entered.countDown();
                try { new CountDownLatch(1).await(); }
                finally { stopped.countDown(); }
            }
        };
        try (LibraryService lib = new LibraryService(TestStorybookProperties.withData(root), mapper()); Harness jobs = new Harness(lib, root, new MediaTools(mapper()), tonies)) {
            var item = lib.publish(Files.writeString(root.resolve("audio.mp3"), "audio"), "Story", 30, "import");
            jobs.start(request(item.id()));
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            jobs.close();
            assertTrue(stopped.await(5, TimeUnit.SECONDS));
            assertFalse(jobs.busy());
            assertEquals("FAILED", jobs.list().get(0).get("stage"));
        }
    }
    @Test void shutdownInterruptsDownloadAndCleansStaging() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        Path[] staging = new Path[1];
        MediaTools media = new MediaTools(mapper()) {
            @Override public Preview preview(String url) {
                return new Preview("abcdefghijk", url, "Video", "Author", 30);
            }
            @Override public Path download(Preview p, Path dir, BiConsumer<String, Integer> progress) throws Exception {
                staging[0] = dir;
                Files.writeString(dir.resolve("partial"), "audio");
                entered.countDown();
                new CountDownLatch(1).await();
                return dir.resolve("audio.mp3");
            }
        };
        try (LibraryService lib = new LibraryService(TestStorybookProperties.withData(root), mapper());
             Harness jobs = new Harness(lib, root, media, new FakeTonie())) {
            jobs.start(videoRequest());
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            jobs.close();
            assertEquals("FAILED", jobs.list().get(0).get("stage"));
            assertNotNull(staging[0]);
            assertFalse(Files.exists(staging[0]));
        }
    }
    static void await(Harness jobs) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (jobs.busy() && System.nanoTime() < end) Thread.sleep(10);
        assertFalse(jobs.busy(), "Job did not finish");
    }

    static final class Harness implements AutoCloseable {
        private final YouTubeJobs youtubeJobs;
        private final TonieJobs tonieJobs;
        private final JobsService jobs;

        Harness(Library library, Path dataRoot, MediaTools media, Tonies tonies) throws Exception {
            Mp3Audio mp3Audio = new Mp3Audio(mapper()) {
                @Override public double probe(Path file) { return 30; }
            };
            var properties = TestStorybookProperties.withData(dataRoot);
            youtubeJobs = new YouTubeJobs(library, properties, media, mp3Audio);
            tonieJobs = new TonieJobs(library, tonies);
            jobs = new JobsService(new JobStore(new FileStorage(properties), mapper()), new AudioJobRecovery());
        }

        void start(JobRequest request) throws Exception {
            jobs.start("library".equals(request.mode()) ? youtubeJobs.create(request) : tonieJobs.create(request));
        }
        boolean busy() { return jobs.busy(); }
        List<Map<String, Object>> list() throws Exception { return jobs.list(); }
        @Override public void close() { jobs.close(); }
    }
}
