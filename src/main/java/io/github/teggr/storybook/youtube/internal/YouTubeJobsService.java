package io.github.teggr.storybook.youtube.internal;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Service;

import io.github.teggr.storybook.StorybookProperties;
import io.github.teggr.storybook.library.Audio;
import io.github.teggr.storybook.library.Library;
import io.github.teggr.storybook.library.LibraryException;
import io.github.teggr.storybook.utils.jobs.Job;
import io.github.teggr.storybook.utils.jobs.JobRequest;
import io.github.teggr.storybook.utils.media.Mp3Audio;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.utils.process.ProcessRunner;
import io.github.teggr.storybook.utils.storage.FileCleanup;
import io.github.teggr.storybook.youtube.Preview;
import io.github.teggr.storybook.youtube.YouTube;

@Service
public class YouTubeJobsService {

    private final Library library;
    private final Path stagingRoot;
    private final YouTube media;
    private final Mp3Audio mp3Audio;

    public YouTubeJobsService(Library library, StorybookProperties properties, YouTube media, Mp3Audio mp3Audio) {
        this.library = library;
        this.stagingRoot = properties.dataDirectory().resolve("youtube");
        this.media = media;
        this.mp3Audio = mp3Audio;
    }

    public Job create(JobRequest request) {
        return new DownloadJob(request);
    }

    private final class DownloadJob implements Job {
        private final JobRequest request;
        private String url, title;
        private volatile Thread worker;
        private volatile boolean cancelled;

        private DownloadJob(JobRequest request) {
            this.request = request;
        }

        @Override
        public void validate() {
            url = Objects.toString(request.url(), "");
            if (!"library".equals(Objects.toString(request.mode(), ""))
                    || url.isBlank() || !Objects.toString(request.audioId(), "").isBlank())
                throw new Problem(400, "Choose a YouTube video to download.");
            media.videoId(url);
            title = Objects.toString(request.title(), "").trim();
            if (title.isBlank() || title.length() > 200)
                throw new Problem(400, "Enter a chapter title of 1-200 characters.");
        }

        @Override
        public Map<String, Object> metadata() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("title", title);
            result.put("mode", "library");
            result.put("audioId", "");
            result.put("tonie", Objects.toString(request.tonie(), ""));
            result.put("position", 0);
            result.put("revision", Objects.toString(request.revision(), ""));
            result.put("url", url);
            return result;
        }

        @Override
        public void execute(Context context) throws Exception {
            worker = Thread.currentThread();
            Path staging = null;
            try {
                if (cancelled) throw new InterruptedException("Job cancelled");
                context.update("PREVIEWING", -1);
                Preview preview = media.preview(url);
                Files.createDirectories(stagingRoot);
                staging = Files.createTempDirectory(stagingRoot, "download-");
                Path mp3 = media.download(preview, staging, context::update);
                context.update("SAVING", -1);
                double duration = mp3Audio.probe(mp3);
                Audio audio = library.publish(mp3, preview.title(), duration, preview.url(), preview.creator());
                context.put("audioId", audio.id());
                try {
                    library.saveArtwork(audio.id(), media.thumbnail(preview.id()));
                } catch (IOException e) {
                    System.err.println("Could not save video artwork: " + e.getClass().getSimpleName());
                    context.put("warning", "Artwork could not be saved; this story will use a fallback image.");
                }
            } finally {
                if (staging != null) {
                    try { FileCleanup.clean(staging); }
                    catch (IOException e) { System.err.println("Could not clean job staging: " + e.getMessage()); }
                }
                worker = null;
            }
        }

        @Override
        public String failureMessage(Exception e, String stage) {
            return !(e instanceof LibraryException) && (e instanceof Problem || e instanceof IOException)
                    ? Objects.toString(e.getMessage(), "The operation failed.")
                    : "The operation failed. Check the backend log.";
        }

        @Override
        public void cancel() {
            cancelled = true;
            Thread thread = worker;
            if (thread != null) {
                thread.interrupt();
                ProcessRunner.stopFor(thread);
            }
        }
    }
}
