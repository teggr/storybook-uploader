package dev.teggr.storybook.server;

import com.codename1.backend.DataAccessException;
import dev.teggr.storybook.ApiContracts.JobRequest;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

final class Jobs implements AutoCloseable {
    private final Library library;
    private final MediaTools media;
    private final TonieService tonies;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicReference<Map<String, Object>> active = new AtomicReference<>();
    private long lastSaved;

    Jobs(Library library, MediaTools media, TonieService tonies) {
        this.library = library; this.media = media; this.tonies = tonies;
    }
    synchronized boolean busy() { return active.get() != null; }
    synchronized Map<String, Object> start(JobRequest request) throws Exception {
        if (busy()) throw new Problem(409, "Another audio job is active. Wait for it to finish.");
        String url = text(request.url()), audioId = text(request.audioId());
        String mode = text(request.mode());
        if (mode.isBlank()) mode = "upload";
        if (!Set.of("upload", "library").contains(mode)) throw new Problem(400, "Invalid job mode.");
        if (url.isBlank() == audioId.isBlank()) throw new Problem(400, "Choose a YouTube video or a library item.");
        if (mode.equals("library") && url.isBlank()) throw new Problem(400, "Choose a YouTube video to download.");
        if (!url.isBlank()) MediaTools.videoId(url); else library.get(audioId);
        String title = text(request.title()).trim();
        if (title.isBlank() || title.length() > 200) throw new Problem(400, "Enter a chapter title of 1-200 characters.");
        if (mode.equals("upload") && (text(request.tonie()).isBlank() || text(request.revision()).isBlank()))
            throw new Problem(400, "Select a Creative Tonie and review its chapter order.");
        int position = mode.equals("upload") ? position(request) : 0;
        if (position < 0) throw new Problem(400, "Choose a valid insertion position.");
        Map<String, Object> job = new LinkedHashMap<>();
        job.put("id", UUID.randomUUID().toString()); job.put("title", title); job.put("stage", "QUEUED");
        job.put("mode", mode);
        job.put("percent", -1); job.put("created", java.time.Instant.now().toString());
        job.put("audioId", audioId); job.put("error", "");
        job.put("tonie", text(request.tonie())); job.put("position", position);
        job.put("revision", text(request.revision())); job.put("url", url);
        library.saveJob(job);
        active.set(job);
        JobRequest immutableRequest = new JobRequest(url, audioId, mode, title, text(request.tonie()),
                text(request.revision()), position);
        executor.submit(() -> execute(immutableRequest));
        return new LinkedHashMap<>(job);
    }
    private static String text(String value) { return Objects.toString(value, ""); }
    private static int position(JobRequest request) {
        return Json.integer(request.position(), "position");
    }
    private void execute(JobRequest request) {
        Path staging = null;
        try {
            Library.Audio audio;
            String title = request.title();
            boolean upload = "upload".equals(request.mode());
            if (!request.url().isBlank()) {
                update("PREVIEWING", -1);
                MediaTools.Preview preview = media.preview(request.url());
                if (upload) checkCapacity(request, preview.duration());
                staging = Files.createTempDirectory(library.staging, "download-");
                Path mp3 = media.download(preview, staging, this::update);
                update("SAVING", -1);
                double duration = media.probe(mp3);
                audio = library.publish(mp3, preview.title(), duration, preview.url(), preview.creator());
                synchronized (this) { active.get().put("audioId", audio.id()); library.saveJob(active.get()); }
                try { library.saveArtwork(audio.id(), media.thumbnail(preview.id())); }
                catch (java.io.IOException e) {
                    System.err.println("Could not save video artwork: " + e.getClass().getSimpleName());
                    synchronized (this) {
                        active.get().put("warning", "Artwork could not be saved; this story will use a fallback image.");
                        library.saveJob(active.get());
                    }
                }
            } else audio = library.get(request.audioId());
            if (upload) {
                checkCapacity(request, audio.duration());
                tonies.upload(request.tonie(), request.revision(), position(request),
                        title, library.file(audio.id()), audio.duration(), this::update);
            }
            update("COMPLETE", 100);
        } catch (Exception e) {
            System.err.println("Audio job failed: " + e.getClass().getSimpleName());
            synchronized (this) {
                Map<String, Object> job = active.get();
                if (job != null) {
                    String stage = Json.text(job, "stage");
                    boolean remote = Set.of("UPLOADING", "COMMITTING", "VERIFYING").contains(stage);
                    job.put("error", (e instanceof Problem || e instanceof java.io.IOException && !(e instanceof DataAccessException)
                            ? Objects.toString(e.getMessage(), "The operation failed.") : "The operation failed. Check the backend log.")
                            + (remote ? " Check the Tonie's chapters before retrying; the remote outcome may be uncertain." : ""));
                }
            }
            update("FAILED", -1);
        } finally {
            if (staging != null) {
                try { MediaTools.clean(staging); }
                catch (Exception e) { System.err.println("Could not clean job staging: " + e.getMessage()); }
            }
            active.set(null);
        }
    }
    private void checkCapacity(JobRequest r, double duration) throws Exception {
        Map<String, Object> t = tonies.destination(r.tonie());
        if (!Json.text(t, "revision").equals(r.revision())) throw new Problem(409, "The Tonie's chapters changed. Refresh and review.");
        if (((Number) t.get("slots")).intValue() <= 0 || duration > ((Number) t.get("remaining")).doubleValue())
            throw new Problem(409, "This Tonie does not have enough chapter or audio capacity.");
        if (position(r) > ((List<?>) t.get("chapters")).size())
            throw new Problem(409, "The selected position is no longer valid.");
    }
    synchronized void update(String stage, int percent) {
        Map<String, Object> job = active.get();
        if (job == null) return;
        boolean changed = !stage.equals(job.get("stage"));
        job.put("stage", stage); job.put("percent", percent);
        long now = System.currentTimeMillis();
        if (changed || now - lastSaved > 500) {
            job.put("updated", java.time.Instant.now().toString());
            try { library.saveJob(job); lastSaved = now; }
            catch (Exception e) { throw new IllegalStateException("Could not persist job status", e); }
        }
    }
    synchronized List<Map<String, Object>> list() throws Exception {
        List<Map<String, Object>> list = library.jobs();
        Map<String, Object> current = active.get();
        if (current != null) {
            list.removeIf(j -> Objects.equals(j.get("id"), current.get("id")));
            list.add(0, new LinkedHashMap<>(current));
        }
        return list;
    }
    public void close() {
        executor.shutdownNow();
        MediaTools.stopAll();
        try {
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) System.err.println("Audio worker did not stop within 10 seconds.");
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
