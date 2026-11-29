package dev.teggr.storybook.server;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.*;
import java.sql.*;
import java.util.*;

final class Library implements AutoCloseable {
    private final Connection db;
    private final FileChannel directoryLock;
    final Path root, staging;
    record Audio(String id, String title, double duration, long bytes, String created, String source, String creator, boolean artwork) {
        Map<String, Object> view() {
            return Map.of("id", id, "title", title, "duration", duration, "bytes", bytes,
                    "created", created, "source", source, "creator", creator,
                    "artwork", artwork ? "/api/artwork/" + id : "");
        }
    }
    Library(Path root) throws Exception {
        this.root = root.toAbsolutePath().normalize();
        staging = this.root.resolve("staging");
        Files.createDirectories(staging);
        directoryLock = FileChannel.open(this.root.resolve(".library.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        Connection connection = null;
        try {
            try {
                if (directoryLock.tryLock() == null) throw new IOException("This audio library is already open in another backend.");
            } catch (OverlappingFileLockException e) {
                throw new IOException("This audio library is already open in another backend.", e);
            }
            connection = DriverManager.getConnection("jdbc:sqlite:" + this.root.resolve("library.db"));
            db = connection;
            initialize();
        } catch (Exception e) {
            if (connection != null) {
                try { connection.close(); } catch (SQLException cleanup) { e.addSuppressed(cleanup); }
            }
            try { directoryLock.close(); } catch (IOException cleanup) { e.addSuppressed(cleanup); }
            throw e;
        }
    }
    private void initialize() throws Exception {
        try (var s = db.createStatement()) {
            s.execute("PRAGMA journal_mode=WAL");
            s.execute("CREATE TABLE IF NOT EXISTS audio (id TEXT PRIMARY KEY,title TEXT NOT NULL,duration REAL NOT NULL,bytes INTEGER NOT NULL,created TEXT NOT NULL,source TEXT NOT NULL)");
            s.execute("CREATE TABLE IF NOT EXISTS jobs (id TEXT PRIMARY KEY,body TEXT NOT NULL)");
        }
        Set<String> columns = new HashSet<>();
        try (var s = db.createStatement(); var r = s.executeQuery("PRAGMA table_info(audio)")) {
            while (r.next()) columns.add(r.getString("name"));
        }
        try (var s = db.createStatement()) {
            if (!columns.contains("creator")) s.execute("ALTER TABLE audio ADD COLUMN creator TEXT NOT NULL DEFAULT ''");
            if (!columns.contains("artwork")) s.execute("ALTER TABLE audio ADD COLUMN artwork BLOB");
        }
        try (var files = Files.list(this.root)) {
            for (Path p : files.filter(p -> p.toString().endsWith(".deleting")).toList()) {
                String id = p.getFileName().toString().replace(".deleting", "");
                boolean exists = list("").stream().anyMatch(a -> a.id().equals(id));
                if (exists) Files.move(p, file(id), StandardCopyOption.REPLACE_EXISTING);
                else Files.delete(p);
            }
        }
        for (var job : jobs()) {
            if (!dev.teggr.storybook.Protocol.terminal(Json.text(job, "stage"))) {
                job.put("stage", "INTERRUPTED");
                job.put("error", "library".equals(Json.text(job, "mode"))
                        ? "The server restarted before the download finished. Check the library before retrying."
                        : "The server restarted. Check the Tonie's chapters before retrying; an upload may have completed.");
                job.put("percent", -1);
                saveJob(job);
            }
        }
        try (var entries = Files.list(staging)) {
            for (Path p : entries.toList()) MediaTools.clean(p);
        }
        // A crash between moving a completed file and committing its metadata leaves an orphan.
        Set<String> known = new HashSet<>();
        for (Audio a : list("")) {
            known.add(a.id());
            if (!Files.isRegularFile(file(a.id()))) throw new IOException("Library file is missing: " + a.id());
        }
        try (var files = Files.list(this.root)) {
            for (Path p : files.filter(p -> p.toString().endsWith(".mp3")).toList()) {
                String id = p.getFileName().toString().replace(".mp3", "");
                if (!known.contains(id)) {
                    Path recovery = this.root.resolve("recovery");
                    Files.createDirectories(recovery);
                    Files.move(p, recovery.resolve(p.getFileName()), StandardCopyOption.REPLACE_EXISTING);
                    System.err.println("An unindexed MP3 was preserved in the library recovery directory: " + id);
                }
            }
        }
    }
    synchronized List<Audio> list(String search) throws SQLException {
        return list(search, "recent");
    }
    synchronized List<Audio> list(String search, String sort) throws SQLException {
        String order = switch (sort) {
            case "", "recent" -> "created DESC, id ASC";
            case "title" -> "title COLLATE NOCASE ASC, created DESC, id ASC";
            default -> throw new Problem(400, "Invalid library sort order.");
        };
        List<Audio> result = new ArrayList<>();
        try (var p = db.prepareStatement("SELECT id,title,duration,bytes,created,source,creator,artwork IS NOT NULL AS has_artwork FROM audio ORDER BY " + order)) {
            try (var r = p.executeQuery()) {
                while (r.next()) {
                    Audio a = new Audio(r.getString("id"), r.getString("title"), r.getDouble("duration"),
                            r.getLong("bytes"), r.getString("created"), r.getString("source"),
                            r.getString("creator"), r.getBoolean("has_artwork"));
                    if (a.title().toLowerCase(Locale.ROOT).contains(search.toLowerCase(Locale.ROOT))) result.add(a);
                }
            }
        }
        return result;
    }
    synchronized Audio get(String id) throws SQLException {
        return list("").stream().filter(a -> a.id().equals(id)).findFirst()
                .orElseThrow(() -> new Problem(404, "Audio was not found in the library."));
    }
    Path file(String id) {
        try { UUID.fromString(id); } catch (IllegalArgumentException e) { throw new Problem(400, "Invalid audio ID."); }
        return root.resolve(id + ".mp3");
    }
    synchronized Audio publish(Path mp3, String title, double duration, String source) throws Exception {
        return publish(mp3, title, duration, source, "");
    }
    synchronized Audio publish(Path mp3, String title, double duration, String source, String creator) throws Exception {
        if (title.isBlank() || title.length() > 200) throw new Problem(400, "Audio titles must contain 1-200 characters.");
        String id = UUID.randomUUID().toString();
        Audio a = new Audio(id, title, duration, Files.size(mp3), java.time.Instant.now().toString(), source, creator, false);
        Path target = file(id);
        Files.move(mp3, target, StandardCopyOption.ATOMIC_MOVE);
        try (var p = db.prepareStatement("INSERT INTO audio (id,title,duration,bytes,created,source,creator) VALUES (?,?,?,?,?,?,?)")) {
            p.setString(1, id); p.setString(2, title); p.setDouble(3, duration);
            p.setLong(4, a.bytes()); p.setString(5, a.created()); p.setString(6, source); p.setString(7, creator); p.executeUpdate();
        } catch (SQLException e) { Files.delete(target); throw e; }
        return a;
    }
    synchronized void saveArtwork(String id, byte[] bytes) throws SQLException {
        file(id);
        try (var p = db.prepareStatement("UPDATE audio SET artwork=? WHERE id=?")) {
            p.setBytes(1, bytes); p.setString(2, id);
            if (p.executeUpdate() != 1) throw new Problem(404, "Audio was not found in the library.");
        }
    }
    synchronized byte[] artwork(String id) throws SQLException {
        file(id);
        try (var p = db.prepareStatement("SELECT artwork FROM audio WHERE id=?")) {
            p.setString(1, id);
            try (var r = p.executeQuery()) {
                if (!r.next()) throw new Problem(404, "Audio was not found in the library.");
                byte[] bytes = r.getBytes(1);
                if (bytes == null) throw new Problem(404, "Artwork is not available.");
                return bytes;
            }
        }
    }
    synchronized void delete(String id) throws Exception {
        get(id);
        Path original = file(id), tombstone = root.resolve(id + ".deleting");
        Files.move(original, tombstone);
        try (var p = db.prepareStatement("DELETE FROM audio WHERE id=?")) {
            p.setString(1, id); p.executeUpdate();
        } catch (SQLException e) { Files.move(tombstone, original); throw e; }
        Files.delete(tombstone);
    }
    synchronized void saveJob(Map<String, Object> job) throws SQLException {
        try (var p = db.prepareStatement("INSERT OR REPLACE INTO jobs VALUES (?,?)")) {
            p.setString(1, Json.text(job, "id")); p.setString(2, Json.write(job)); p.executeUpdate();
        }
    }
    synchronized List<Map<String, Object>> jobs() throws Exception {
        List<Map<String, Object>> result = new ArrayList<>();
        try (var s = db.createStatement(); var r = s.executeQuery("SELECT body FROM jobs ORDER BY rowid DESC LIMIT 50")) {
            while (r.next()) result.add(Json.object(r.getString(1)));
        }
        return result;
    }
    public synchronized void close() throws Exception {
        try { db.close(); } finally { directoryLock.close(); }
    }
}
