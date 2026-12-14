package io.github.teggr.storybook.library.internal;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;

import io.github.teggr.storybook.library.Audio;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

public final class FileStore {
    record StoredAudio(String id, String title, double duration, long bytes, String created,
                       String source, String creator, byte[] artwork) {
        Audio view() {
            return new Audio(id, title, duration, bytes, created, source, creator, artwork != null);
        }
    }
    record StoredJob(long order, Map<String, Object> job) {}

    private final Path audio, jobs;
    private final ObjectMapper mapper;

    FileStore(Path root, ObjectMapper mapper) throws IOException {
        this.mapper = mapper;
        Path records = root.resolve("records");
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

    private static List<Path> files(Path directory) throws IOException {
        try (var stream = Files.list(directory)) {
            return stream.filter(path -> path.getFileName().toString().endsWith(".json")).toList();
        } catch (IOException e) {
            throw new Failure(e);
        }
    }

    private <T> T read(Path path, Class<T> type) throws IOException {
        try {
            return mapper.readerFor(type)
                    .with(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
                          DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES,
                          DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                          DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .readValue(path.toFile());
        }
        catch (JacksonException e) { throw new Failure(e); }
    }

    private void write(Path path, Object value) throws IOException {
        Path temp = null;
        try {
            temp = Files.createTempFile(path.getParent(), ".write-", ".tmp");
            mapper.writeValue(temp.toFile(), value);
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | JacksonException e) {
            if (temp != null) {
                try { Files.deleteIfExists(temp); } catch (IOException cleanup) { e.addSuppressed(cleanup); }
            }
            throw new Failure(e);
        }
    }

    public static final class Failure extends IOException {
        Failure(Exception cause) { super("The file storage operation failed.", cause); }
    }
}
