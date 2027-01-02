package dev.teggr.storybook.server;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

final class FileStore {
    record StoredAudio(String id, String title, double duration, long bytes, String created,
                       String source, String creator, byte[] artwork) {
        Library.Audio view() {
            return new Library.Audio(id, title, duration, bytes, created, source, creator, artwork != null);
        }
    }
    record StoredJob(long order, Map<String, Object> job) {}

    private final Path audio, jobs;

    FileStore(Path root) throws IOException {
        Path records = root.resolve("records");
        if (!Files.exists(records) && Files.exists(root.resolve("library.db")))
            throw new IOException("This library uses SQLite. Stop the backend and run scripts/SqliteToFiles.java before starting it.");
        audio = records.resolve("audio");
        jobs = records.resolve("jobs");
        try {
            if (Files.exists(records)) {
                if (!Files.isDirectory(audio) || !Files.isDirectory(jobs))
                    throw new IOException("The records directory is incomplete: " + records);
            } else {
                Files.createDirectories(audio);
                Files.createDirectories(jobs);
            }
        } catch (IOException e) {
            throw new Failure(e);
        }
    }

    List<StoredAudio> audio() throws IOException {
        List<StoredAudio> result = new ArrayList<>();
        for (Path path : files(audio)) {
            StoredAudio item = read(path, StoredAudio.class);
            if (item == null || item.id() == null || !path.getFileName().toString().equals(item.id() + ".json")
                    || item.title() == null || item.created() == null || item.source() == null || item.creator() == null)
                throw new Failure(new IOException("Invalid audio record: " + path));
            try { UUID.fromString(item.id()); }
            catch (IllegalArgumentException e) { throw new Failure(new IOException("Invalid audio ID: " + path, e)); }
            result.add(item);
        }
        return result;
    }

    StoredAudio audio(String id) throws IOException {
        Path path = audio.resolve(id + ".json");
        if (!Files.exists(path)) return null;
        StoredAudio item = read(path, StoredAudio.class);
        if (item == null || !id.equals(item.id()) || item.title() == null || item.created() == null
                || item.source() == null || item.creator() == null)
            throw new Failure(new IOException("Invalid audio record: " + path));
        return item;
    }

    void saveAudio(StoredAudio item) throws IOException {
        write(audio.resolve(item.id() + ".json"), item);
    }

    void deleteAudio(String id) throws IOException {
        try { Files.delete(audio.resolve(id + ".json")); }
        catch (IOException e) { throw new Failure(e); }
    }

    List<StoredJob> jobs() throws IOException {
        List<StoredJob> result = new ArrayList<>();
        for (Path path : files(jobs)) {
            StoredJob job = read(path, StoredJob.class);
            if (job == null || job.job() == null || Json.text(job.job(), "id").isEmpty()
                    || !path.getFileName().toString().equals(jobFileName(Json.text(job.job(), "id"))))
                throw new Failure(new IOException("Invalid job record: " + path));
            result.add(job);
        }
        result.sort(Comparator.comparingLong(StoredJob::order).reversed());
        return result;
    }

    void saveJob(Map<String, Object> job) throws IOException {
        String id = Json.text(job, "id");
        if (id.isEmpty()) throw new Failure(new IOException("Job ID is required"));
        long order = jobs().stream().mapToLong(StoredJob::order).max().orElse(0);
        if (order == Long.MAX_VALUE) throw new Failure(new IOException("Job order exhausted"));
        write(jobs.resolve(jobFileName(id)), new StoredJob(order + 1, job));
    }

    private static String jobFileName(String id) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(id.getBytes(StandardCharsets.UTF_8)) + ".json";
    }

    private static List<Path> files(Path directory) throws IOException {
        try (var stream = Files.list(directory)) {
            return stream.filter(path -> path.getFileName().toString().endsWith(".json")).toList();
        } catch (IOException e) {
            throw new Failure(e);
        }
    }

    private static <T> T read(Path path, Class<T> type) throws IOException {
        try {
            return Json.MAPPER.readerFor(type)
                    .with(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
                          DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES,
                          DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readValue(path.toFile());
        }
        catch (JacksonException e) { throw new Failure(e); }
    }

    private static void write(Path path, Object value) throws IOException {
        Path temp = null;
        try {
            temp = Files.createTempFile(path.getParent(), ".write-", ".tmp");
            Json.MAPPER.writeValue(temp.toFile(), value);
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | JacksonException e) {
            if (temp != null) {
                try { Files.deleteIfExists(temp); } catch (IOException cleanup) { e.addSuppressed(cleanup); }
            }
            throw new Failure(e);
        }
    }

    static final class Failure extends IOException {
        Failure(Exception cause) { super("The file storage operation failed.", cause); }
    }
}
