package io.github.teggr.storybook.youtube;

import io.github.teggr.storybook.library.Audio;
import io.github.teggr.storybook.library.internal.FileStore;
import io.github.teggr.storybook.library.internal.LibraryService;
import io.github.teggr.storybook.tonie.Tonies;
import io.github.teggr.storybook.utils.Values;
import io.github.teggr.storybook.utils.jobs.Job;
import io.github.teggr.storybook.utils.jobs.JobRecovery;
import io.github.teggr.storybook.utils.jobs.JobRequest;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.youtube.media.MediaTools;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class AudioJobs implements JobRecovery {
    private final LibraryService library;
    private final MediaTools media;
    private final Tonies tonies;

    public AudioJobs(LibraryService library, MediaTools media, Tonies tonies) {
        this.library = library;
        this.media = media;
        this.tonies = tonies;
    }

    public Job create(JobRequest request) {
        return new AudioJob(request);
    }

    @Override
    public String interruptionMessage(Map<String, Object> job) {
        return "library".equals(Values.text(job, "mode"))
                ? "The server restarted before the download finished. Check the library before retrying."
                : "The server restarted. Check the Tonie's chapters before retrying; an upload may have completed.";
    }

    private final class AudioJob implements Job {
        private final JobRequest request;
        private String url, audioId, mode, title, tonie, revision;
        private int position;
        private volatile Thread worker;
        private volatile boolean cancelled;

        private AudioJob(JobRequest request) {
            this.request = request;
        }

        @Override
        public void validate() throws Exception {
            url = text(request.url());
            audioId = text(request.audioId());
            mode = text(request.mode());
            if (mode.isBlank()) mode = "upload";
            if (!Set.of("upload", "library").contains(mode)) throw new Problem(400, "Invalid job mode.");
            if (url.isBlank() == audioId.isBlank()) throw new Problem(400, "Choose a YouTube video or a library item.");
            if (mode.equals("library") && url.isBlank()) throw new Problem(400, "Choose a YouTube video to download.");
            if (!url.isBlank()) MediaTools.videoId(url); else library.get(audioId);
            title = text(request.title()).trim();
            if (title.isBlank() || title.length() > 200) throw new Problem(400, "Enter a chapter title of 1-200 characters.");
            tonie = text(request.tonie());
            revision = text(request.revision());
            if (mode.equals("upload") && (tonie.isBlank() || revision.isBlank()))
                throw new Problem(400, "Select a Creative Tonie and review its chapter order.");
            position = mode.equals("upload") ? Values.integer(request.position(), "position") : 0;
            if (position < 0) throw new Problem(400, "Choose a valid insertion position.");
        }

        @Override
        public Map<String, Object> metadata() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("title", title);
            result.put("mode", mode);
            result.put("audioId", audioId);
            result.put("tonie", tonie);
            result.put("position", position);
            result.put("revision", revision);
            result.put("url", url);
            return result;
        }

        @Override
        public void execute(Context context) throws Exception {
            worker = Thread.currentThread();
            if (cancelled) throw new InterruptedException("Job cancelled");
            Path staging = null;
            try {
                Audio audio;
                boolean upload = mode.equals("upload");
                if (!url.isBlank()) {
                    context.update("PREVIEWING", -1);
                    MediaTools.Preview preview = media.preview(url);
                    if (upload) tonies.checkCapacity(tonie, revision, position, preview.duration());
                    staging = Files.createTempDirectory(library.staging, "download-");
                    Path mp3 = media.download(preview, staging, context::update);
                    context.update("SAVING", -1);
                    double duration = media.probe(mp3);
                    audio = library.publish(mp3, preview.title(), duration, preview.url(), preview.creator());
                    context.put("audioId", audio.id());
                    try {
                        library.saveArtwork(audio.id(), media.thumbnail(preview.id()));
                    } catch (IOException e) {
                        System.err.println("Could not save video artwork: " + e.getClass().getSimpleName());
                        context.put("warning", "Artwork could not be saved; this story will use a fallback image.");
                    }
                } else {
                    audio = library.get(audioId);
                }
                if (upload) {
                    tonies.checkCapacity(tonie, revision, position, audio.duration());
                    tonies.upload(tonie, revision, position, title, library.file(audio.id()), audio.duration(), context::update);
                }
            } finally {
                if (staging != null) {
                    try { MediaTools.clean(staging); }
                    catch (IOException e) { System.err.println("Could not clean job staging: " + e.getMessage()); }
                }
                worker = null;
            }
        }

        @Override
        public String failureMessage(Exception e, String stage) {
            boolean remote = Set.of("UPLOADING", "COMMITTING", "VERIFYING").contains(stage);
            String message = e instanceof Problem || e instanceof IOException && !(e instanceof FileStore.Failure)
                    ? Objects.toString(e.getMessage(), "The operation failed.")
                    : "The operation failed. Check the backend log.";
            return message + (remote ? " Check the Tonie's chapters before retrying; the remote outcome may be uncertain." : "");
        }

        @Override
        public void cancel() {
            cancelled = true;
            Thread thread = worker;
            if (thread != null) {
                thread.interrupt();
                MediaTools.stopFor(thread);
            }
        }
    }

    private static String text(String value) {
        return Objects.toString(value, "");
    }
}
