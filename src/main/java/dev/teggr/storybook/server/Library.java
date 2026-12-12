package dev.teggr.storybook.server;

import dev.teggr.storybook.ApiContracts.AudioView;
import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

final class Library implements AutoCloseable {
    private final FileStore store;
    private final FileChannel directoryLock;
    final Path root, staging;
    record Audio(String id, String title, double duration, long bytes, String created, String source, String creator, boolean artwork) {
        AudioView view() {
            return new AudioView(id, title, duration, bytes, created, source, creator,
                    artwork ? "/api/artwork/" + id : "");
        }
    }
    Library(Path root) throws Exception {
        this.root = root.toAbsolutePath().normalize();
        staging = this.root.resolve("staging");
        Files.createDirectories(staging);
        directoryLock = FileChannel.open(this.root.resolve(".library.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            try {
                if (directoryLock.tryLock() == null) throw new IOException("This audio library is already open in another backend.");
            } catch (OverlappingFileLockException e) {
                throw new IOException("This audio library is already open in another backend.", e);
            }
            store = new FileStore(this.root);
            initialize();
        } catch (Exception e) {
            try { directoryLock.close(); } catch (IOException cleanup) { e.addSuppressed(cleanup); }
            throw e;
        }
    }
    private void initialize() throws Exception {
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
    synchronized List<Audio> list(String search) throws IOException {
        return list(search, "recent");
    }
    synchronized List<Audio> list(String search, String sort) throws IOException {
        Comparator<Audio> recent = Comparator.comparing(Audio::created).reversed().thenComparing(Audio::id);
        Comparator<Audio> order = switch (sort) {
            case "", "recent" -> recent;
            case "title" -> Comparator.comparing((Audio a) -> sqliteNoCase(a.title()),
                    (a, b) -> Arrays.compareUnsigned(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8)))
                    .thenComparing(recent);
            default -> throw new Problem(400, "Invalid library sort order.");
        };
        List<Audio> result = new ArrayList<>();
        for (FileStore.StoredAudio item : store.audio()) {
            Audio a = item.view();
            if (a.title().toLowerCase(Locale.ROOT).contains(search.toLowerCase(Locale.ROOT))) result.add(a);
        }
        result.sort(order);
        return result;
    }
    private static String sqliteNoCase(String value) {
        StringBuilder result = new StringBuilder(value.length());
        for (char c : value.toCharArray()) result.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        return result.toString();
    }
    synchronized Audio get(String id) throws IOException {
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
        try {
            store.saveAudio(new FileStore.StoredAudio(id, title, duration, a.bytes(), a.created(), source, creator, null));
        } catch (IOException e) {
            try { Files.delete(target); } catch (IOException cleanup) { e.addSuppressed(cleanup); }
            throw e;
        }
        return a;
    }
    /** Adds an exported item with its original identity and metadata; an existing ID is never overwritten. */
    synchronized Audio restore(Path mp3, String id, String title, double duration, String created, String source,
                               String creator, byte[] artwork) throws Exception {
        Path target = file(id);
        if (title.isBlank() || title.length() > 200) throw new Problem(400, "Audio titles must contain 1-200 characters.");
        if (created.isBlank() || created.length() > 64) throw new Problem(400, "The created timestamp must contain 1-64 characters.");
        if (source.length() > 2048 || creator.length() > 512) throw new Problem(400, "The source or creator is too long.");
        if (store.audio(id) != null || Files.exists(target))
            throw new Problem(409, "Audio " + id + " is already in the library.");
        long bytes = Files.size(mp3);
        Files.move(mp3, target, StandardCopyOption.ATOMIC_MOVE);
        try {
            store.saveAudio(new FileStore.StoredAudio(id, title, duration, bytes, created, source, creator, artwork));
        } catch (IOException e) {
            try { Files.delete(target); } catch (IOException cleanup) { e.addSuppressed(cleanup); }
            throw e;
        }
        return new Audio(id, title, duration, bytes, created, source, creator, artwork != null);
    }
    synchronized void saveArtwork(String id, byte[] bytes) throws IOException {
        file(id);
        FileStore.StoredAudio item = store.audio(id);
        if (item == null) throw new Problem(404, "Audio was not found in the library.");
        store.saveAudio(new FileStore.StoredAudio(item.id(), item.title(), item.duration(), item.bytes(),
                item.created(), item.source(), item.creator(), bytes));
    }
    synchronized byte[] artwork(String id) throws IOException {
        file(id);
        FileStore.StoredAudio item = store.audio(id);
        if (item == null) throw new Problem(404, "Audio was not found in the library.");
        byte[] bytes = item.artwork();
        if (bytes == null) throw new Problem(404, "Artwork is not available.");
        return bytes;
    }
    synchronized void delete(String id) throws Exception {
        get(id);
        Path original = file(id), tombstone = root.resolve(id + ".deleting");
        Files.move(original, tombstone);
        try {
            store.deleteAudio(id);
        } catch (IOException e) {
            try { Files.move(tombstone, original); } catch (IOException cleanup) { e.addSuppressed(cleanup); }
            throw e;
        }
        Files.delete(tombstone);
    }
    synchronized void saveJob(Map<String, Object> job) throws IOException {
        store.saveJob(job);
    }
    synchronized List<Map<String, Object>> jobs() throws Exception {
        List<Map<String, Object>> result = new ArrayList<>();
        for (FileStore.StoredJob job : store.jobs().stream().limit(50).toList())
            result.add(job.job());
        return result;
    }
    public synchronized void close() throws Exception {
        directoryLock.close();
    }
}
