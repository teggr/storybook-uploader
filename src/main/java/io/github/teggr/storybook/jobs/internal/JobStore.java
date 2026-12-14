package io.github.teggr.storybook.jobs.internal;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

import org.springframework.stereotype.Component;

import io.github.teggr.storybook.StorybookProperties;
import io.github.teggr.storybook.utils.Values;

@Component
public class JobStore {

    record StoredJob(long order, Map<String, Object> job) {}

    private final Path jobs;
    private final ObjectMapper mapper;

    public JobStore(StorybookProperties properties, ObjectMapper mapper) throws IOException {
        this.mapper = mapper;
        Path records = properties.dataDirectory().resolve("records");
        jobs = records.resolve("jobs");
        try {
            if (Files.exists(records)) {
                if ( !Files.isDirectory(jobs))
                    throw new IOException("The records directory is incomplete: " + records);
            } else {
                
                Files.createDirectories(jobs);
            }
        } catch (IOException e) {
            throw new Failure(e);
        }
    }

    List<StoredJob> jobs() throws IOException {
        List<StoredJob> result = new ArrayList<>();
        for (Path path : files(jobs)) {
            StoredJob job = read(path, StoredJob.class);
            if (job == null || job.job() == null || Values.text(job.job(), "id").isEmpty()
                    || !path.getFileName().toString().equals(jobFileName(Values.text(job.job(), "id"))))
                throw new Failure(new IOException("Invalid job record: " + path));
            result.add(job);
        }
        result.sort(Comparator.comparingLong(StoredJob::order).reversed());
        return result;
    }

    void saveJob(Map<String, Object> job) throws IOException {
        String id = Values.text(job, "id");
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
