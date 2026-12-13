//JAVA 25+
//DEPS org.xerial:sqlite-jdbc:3.46.1.0
//DEPS com.fasterxml.jackson.core:jackson-databind:2.22.4
//DEPS org.slf4j:slf4j-simple:2.0.17

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.*;

public class SqliteToFiles {
    private static final ObjectMapper JSON = new ObjectMapper();

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.err.println("Usage: jbang scripts/SqliteToFiles.java <data-directory>");
            System.exit(2);
        }
        Path root = Path.of(args[0]).toAbsolutePath().normalize();
        if (!Files.isRegularFile(root.resolve("library.db")))
            throw new IOException("No library.db found in " + root);
        try (FileChannel channel = FileChannel.open(root.resolve(".library.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            FileLock acquired;
            try { acquired = channel.tryLock(); }
            catch (OverlappingFileLockException e) { throw new IOException("The library is already open.", e); }
            if (acquired == null) throw new IOException("The library is already open. Stop the backend first.");
            try (FileLock lock = acquired) {
                migrate(root);
            }
        }
    }

    private static void migrate(Path root) throws Exception {
        Path target = root.resolve("records");
        if (Files.exists(target)) throw new IOException("The records directory already exists; nothing was changed.");
        Path staging = Files.createTempDirectory(root, ".sqlite-migration-");
        try {
            Path audio = Files.createDirectory(staging.resolve("audio"));
            Path jobs = Files.createDirectory(staging.resolve("jobs"));
            int audioCount = 0, jobCount = 0;
            try (Connection db = DriverManager.getConnection("jdbc:sqlite:" + root.resolve("library.db"));
                 Statement statement = db.createStatement()) {
                statement.execute("PRAGMA query_only=ON");
                db.setAutoCommit(false);
                Set<String> columns = new HashSet<>();
                try (ResultSet rows = statement.executeQuery("PRAGMA table_info(audio)")) {
                    while (rows.next()) columns.add(rows.getString("name"));
                }
                if (!columns.containsAll(Set.of("id", "title", "duration", "bytes", "created", "source")))
                    throw new IOException("The SQLite audio table is missing required columns.");
                String creator = columns.contains("creator") ? "creator" : "'' AS creator";
                String artwork = columns.contains("artwork") ? "artwork" : "NULL AS artwork";
                try (ResultSet rows = statement.executeQuery("SELECT id,title,duration,bytes,created,source," + creator + "," + artwork + " FROM audio")) {
                    while (rows.next()) {
                        String id = rows.getString("id");
                        try { UUID.fromString(id); }
                        catch (IllegalArgumentException | NullPointerException e) { throw new IOException("Invalid audio ID in SQLite.", e); }
                        if (!Files.isRegularFile(root.resolve(id + ".mp3")) && !Files.isRegularFile(root.resolve(id + ".deleting")))
                            throw new IOException("Missing audio file for " + id);
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("id", id);
                        item.put("title", Objects.requireNonNull(rows.getString("title"), "audio title"));
                        item.put("duration", rows.getDouble("duration"));
                        item.put("bytes", rows.getLong("bytes"));
                        item.put("created", Objects.requireNonNull(rows.getString("created"), "audio created"));
                        item.put("source", Objects.requireNonNull(rows.getString("source"), "audio source"));
                        item.put("creator", Objects.requireNonNull(rows.getString("creator"), "audio creator"));
                        item.put("artwork", rows.getBytes("artwork"));
                        JSON.writeValue(audio.resolve(id + ".json").toFile(), item);
                        audioCount++;
                    }
                }
                boolean hasJobs;
                try (ResultSet rows = statement.executeQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='jobs'")) {
                    hasJobs = rows.next();
                }
                if (hasJobs) try (ResultSet rows = statement.executeQuery("SELECT rowid,id,body FROM jobs ORDER BY rowid")) {
                    while (rows.next()) {
                        String id = rows.getString("id");
                        Map<String, Object> job = JSON.readValue(rows.getString("body"), new TypeReference<Map<String, Object>>() {});
                        if (id == null || id.isEmpty() || !id.equals(job.get("id")))
                            throw new IOException("Invalid job ID in SQLite.");
                        String filename = Base64.getUrlEncoder().withoutPadding().encodeToString(id.getBytes(StandardCharsets.UTF_8)) + ".json";
                        JSON.writeValue(jobs.resolve(filename).toFile(), Map.of("order", rows.getLong("rowid"), "job", job));
                        jobCount++;
                    }
                }
            }
            Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE);
            System.out.printf("Migrated %d audio items and %d jobs. The original SQLite database was preserved.%n", audioCount, jobCount);
        } finally {
            if (Files.exists(staging)) {
                try (var paths = Files.walk(staging)) {
                    for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
                }
            }
        }
    }
}
