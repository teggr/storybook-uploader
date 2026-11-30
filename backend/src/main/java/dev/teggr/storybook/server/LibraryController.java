package dev.teggr.storybook.server;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import jakarta.servlet.http.HttpServletRequest;
import dev.teggr.storybook.ApiContracts.AudioList;
import dev.teggr.storybook.ApiContracts.AudioView;
import java.io.EOFException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;

@RestController
public class LibraryController {
    private static final long MAX_ARTWORK_BYTES = 2_000_000;
    private final Library library;
    private final MediaTools media;
    private final Jobs jobs;

    public LibraryController(Library library, MediaTools media, Jobs jobs) {
        this.library = library;
        this.media = media;
        this.jobs = jobs;
    }

    @GetMapping("/api/library")
    public AudioList list(@RequestParam(value = "q", required = false) String query,
                          @RequestParam(value = "sort", required = false) String sort) throws Exception {
        return new AudioList(library.list(Objects.toString(query, ""),
                Objects.toString(sort, "recent")).stream().map(Library.Audio::view).toList());
    }

    @PostMapping("/api/library")
    @ResponseStatus(HttpStatus.CREATED)
    public AudioView importAudio(@RequestPart(value = "file", required = false) MultipartFile part)
            throws Exception {
        synchronized (jobs) {
            if (jobs.busy()) throw new Problem(409, "Wait for the current job before importing audio.");
            if (part == null || part.getOriginalFilename() == null) throw new Problem(400, "Choose an MP3 file.");
            if (part.getSize() > MediaTools.MAX_BYTES) throw new Problem(413, "MP3 files must be at most 250 MiB.");
            String title = part.getOriginalFilename().replace('\\', '/');
            title = title.substring(title.lastIndexOf('/') + 1).replaceFirst("(?i)\\.mp3$", "").trim();
            if (title.isBlank() || title.length() > 200) throw new Problem(400, "The file name must contain 1-200 characters.");
            Path dir = Files.createTempDirectory(library.staging, "import-");
            try {
                Path mp3 = spool(part, dir);
                return library.publish(mp3, title, media.probe(mp3), "import").view();
            } finally { MediaTools.clean(dir); }
        }
    }

    /** Adds an exported item with its original ID, created time, source, creator and artwork (see scripts/storybook-migrate.java). */
    @PostMapping("/api/library/restore")
    @ResponseStatus(HttpStatus.CREATED)
    public AudioView restoreAudio(@RequestParam(value = "id", required = false) String id,
                                  @RequestParam(value = "title", required = false) String title,
                                  @RequestParam(value = "created", required = false) String created,
                                  @RequestParam(value = "source", required = false) String source,
                                  @RequestParam(value = "creator", required = false) String creator,
                                  @RequestPart(value = "file", required = false) MultipartFile part,
                                  @RequestPart(value = "artwork", required = false) MultipartFile artwork)
            throws Exception {
        synchronized (jobs) {
            if (jobs.busy()) throw new Problem(409, "Wait for the current job before restoring audio.");
            if (part == null || part.getSize() == 0) throw new Problem(400, "Choose an MP3 file.");
            if (part.getSize() > MediaTools.MAX_BYTES) throw new Problem(413, "MP3 files must be at most 250 MiB.");
            if (id == null || title == null || created == null) throw new Problem(400, "Audio id, title and created time are required.");
            library.file(id);
            byte[] image = null;
            if (artwork != null && artwork.getSize() > 0) {
                if (artwork.getSize() > MAX_ARTWORK_BYTES) throw new Problem(413, "Artwork must be at most 2 MB.");
                image = artwork.getBytes();
                try { MediaTools.validateThumbnail(image); }
                catch (IOException e) { throw new Problem(400, "Artwork must be a complete JPEG image."); }
            }
            Path dir = Files.createTempDirectory(library.staging, "restore-");
            try {
                Path mp3 = spool(part, dir);
                return library.restore(mp3, id, title, media.probe(mp3), created,
                        Objects.toString(source, ""), Objects.toString(creator, ""), image).view();
            } finally { MediaTools.clean(dir); }
        }
    }

    private static Path spool(MultipartFile part, Path dir) throws IOException {
        Path mp3 = dir.resolve("audio.mp3");
        try (var in = part.getInputStream(); var out = Files.newOutputStream(mp3)) {
            byte[] buffer = new byte[65536]; long size = 0; int n;
            while ((n = in.read(buffer)) != -1) {
                size += n;
                if (size > MediaTools.MAX_BYTES) throw new Problem(413, "MP3 files must be at most 250 MiB.");
                out.write(buffer, 0, n);
            }
        }
        return mp3;
    }

    @DeleteMapping("/api/library/{*id}")
    public ResponseEntity<String> delete(@PathVariable("id") String id) throws Exception {
        id = pathId(id);
        synchronized (jobs) {
            if (jobs.busy()) throw new Problem(409, "Wait for the current job before deleting audio.");
            library.delete(id);
        }
        return Responses.json(200, Map.of("deleted", true));
    }

    @GetMapping("/api/artwork/{*id}")
    public ResponseEntity<byte[]> artwork(@PathVariable("id") String id) throws Exception {
        return ResponseEntity.ok().header("Content-Type", "image/jpeg")
                .header("Cache-Control", "private, max-age=3600").body(library.artwork(pathId(id)));
    }

    @GetMapping("/api/audio/{*id}")
    public ResponseEntity<StreamingResponseBody> audio(HttpServletRequest request, @PathVariable("id") String id) throws Exception {
        id = pathId(id);
        Library.Audio item = library.get(id);
        Path file = library.file(id);
        long length = item.bytes(), start = 0, end = length - 1;
        String range = request.getHeader("Range");
        int status = 200;
        if (range != null) {
            if (!range.matches("bytes=\\d*-\\d*") || range.equals("bytes=-"))
                return rangeError(request, length);
            String[] parts = range.substring(6).split("-", -1);
            try {
                if (parts[0].isEmpty()) start = Math.max(0, length - Long.parseLong(parts[1]));
                else {
                    start = Long.parseLong(parts[0]);
                    if (!parts[1].isEmpty()) end = Math.min(end, Long.parseLong(parts[1]));
                }
            } catch (NumberFormatException error) { return rangeError(request, length); }
            if (start >= length || end < start) return rangeError(request, length);
            status = 206;
        }
        final long offset = start, count = end - start + 1;
        StreamingResponseBody stream = out -> {
            try (var in = Files.newInputStream(file)) {
                in.skipNBytes(offset);
                byte[] buffer = new byte[65536]; long remaining = count;
                while (remaining > 0) {
                    int n = in.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                    if (n < 0) throw new EOFException("Library audio was truncated.");
                    out.write(buffer, 0, n); remaining -= n;
                }
            }
        };
        var response = ResponseEntity.status(status).header("Content-Type", "audio/mpeg")
                .header("Accept-Ranges", "bytes").header("Cache-Control", "no-store").contentLength(count);
        if (status == 206) response.header("Content-Range", "bytes " + start + "-" + end + "/" + length);
        return response.body("HEAD".equals(request.getMethod()) ? null : stream);
    }

    @RequestMapping(value = "/api/audio/{*id}", method = RequestMethod.HEAD)
    public ResponseEntity<StreamingResponseBody> headAudio(HttpServletRequest request, @PathVariable("id") String id) throws Exception {
        return audio(request, id);
    }

    private static ResponseEntity<StreamingResponseBody> rangeError(HttpServletRequest request, long length) {
        byte[] body = "Invalid audio range.".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return ResponseEntity.status(416).header("Content-Type", "text/plain")
                .header("Content-Range", "bytes */" + length).contentLength(body.length)
                .body("HEAD".equals(request.getMethod()) ? null : out -> out.write(body));
    }

    private static String pathId(String id) { return id.startsWith("/") ? id.substring(1) : id; }
}
