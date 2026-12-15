package io.github.teggr.storybook.tonie;

import io.github.teggr.storybook.library.Audio;
import io.github.teggr.storybook.library.internal.FileStore;
import io.github.teggr.storybook.library.internal.LibraryService;
import io.github.teggr.storybook.utils.Values;
import io.github.teggr.storybook.utils.jobs.Job;
import io.github.teggr.storybook.utils.jobs.JobRequest;
import io.github.teggr.storybook.utils.problems.Problem;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class TonieJobs {
    private final LibraryService library;
    private final Tonies tonies;

    public TonieJobs(LibraryService library, Tonies tonies) {
        this.library = library;
        this.tonies = tonies;
    }

    public Job create(JobRequest request) {
        return new UploadJob(request);
    }

    private final class UploadJob implements Job {
        private final JobRequest request;
        private String audioId, title, tonie, revision;
        private int position;
        private volatile Thread worker;
        private volatile boolean cancelled;

        private UploadJob(JobRequest request) {
            this.request = request;
        }

        @Override
        public void validate() throws Exception {
            audioId = Objects.toString(request.audioId(), "");
            String mode = Objects.toString(request.mode(), "");
            if ((!mode.isBlank() && !"upload".equals(mode))
                    || !Objects.toString(request.url(), "").isBlank() || audioId.isBlank())
                throw new Problem(400, "Choose a saved library item to upload.");
            library.get(audioId);
            title = Objects.toString(request.title(), "").trim();
            if (title.isBlank() || title.length() > 200)
                throw new Problem(400, "Enter a chapter title of 1-200 characters.");
            tonie = Objects.toString(request.tonie(), "");
            revision = Objects.toString(request.revision(), "");
            if (tonie.isBlank() || revision.isBlank())
                throw new Problem(400, "Select a Creative Tonie and review its chapter order.");
            position = Values.integer(request.position(), "position");
            if (position < 0) throw new Problem(400, "Choose a valid insertion position.");
        }

        @Override
        public Map<String, Object> metadata() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("title", title);
            result.put("mode", "upload");
            result.put("audioId", audioId);
            result.put("tonie", tonie);
            result.put("position", position);
            result.put("revision", revision);
            result.put("url", "");
            return result;
        }

        @Override
        public void execute(Context context) throws Exception {
            worker = Thread.currentThread();
            try {
                if (cancelled) throw new InterruptedException("Job cancelled");
                Audio audio = library.get(audioId);
                tonies.checkCapacity(tonie, revision, position, audio.duration());
                tonies.upload(tonie, revision, position, title, library.file(audio.id()), audio.duration(), context::update);
            } finally {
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
            if (thread != null) thread.interrupt();
        }
    }
}
