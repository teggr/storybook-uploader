package dev.teggr.storybook.server;

import com.codename1.backend.HttpServer;
import com.codename1.backend.annotations.DeleteMapping;
import com.codename1.backend.annotations.GetMapping;
import com.codename1.backend.annotations.PathVariable;
import com.codename1.backend.annotations.PostMapping;
import com.codename1.backend.annotations.RequestMapping;
import com.codename1.backend.annotations.RequestParam;
import com.codename1.backend.annotations.RequestPart;
import com.codename1.backend.annotations.ResponseStatus;
import com.codename1.backend.annotations.RestController;
import dev.teggr.storybook.ApiContracts.AudioList;
import dev.teggr.storybook.ApiContracts.AudioView;
import java.io.EOFException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;

@RestController
public class LibraryController {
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
    @ResponseStatus(201)
    public AudioView importAudio(@RequestPart(value = "file", required = false) HttpServer.Part part)
            throws Exception {
        synchronized (jobs) {
            if (jobs.busy()) throw new Problem(409, "Wait for the current job before importing audio.");
            if (part == null || part.getFilename() == null) throw new Problem(400, "Choose an MP3 file.");
            if (part.getLength() > MediaTools.MAX_BYTES) throw new Problem(413, "MP3 files must be at most 250 MiB.");
            String title = part.getFilename().replace('\\', '/');
            title = title.substring(title.lastIndexOf('/') + 1).replaceFirst("(?i)\\.mp3$", "").trim();
            if (title.isBlank() || title.length() > 200) throw new Problem(400, "The file name must contain 1-200 characters.");
            Path dir = Files.createTempDirectory(library.staging, "import-");
            try {
                Path mp3 = dir.resolve("audio.mp3");
                try (var in = part.getInputStream(); var out = Files.newOutputStream(mp3)) {
                    byte[] buffer = new byte[65536]; long size = 0; int n;
                    while ((n = in.read(buffer)) != -1) {
                        size += n;
                        if (size > MediaTools.MAX_BYTES) throw new Problem(413, "MP3 files must be at most 250 MiB.");
                        out.write(buffer, 0, n);
                    }
                }
                return library.publish(mp3, title, media.probe(mp3), "import").view();
            } finally { MediaTools.clean(dir); }
        }
    }

    @DeleteMapping("/api/library/{*id}")
    public HttpServer.Response delete(@PathVariable("id") String id) throws Exception {
        synchronized (jobs) {
            if (jobs.busy()) throw new Problem(409, "Wait for the current job before deleting audio.");
            library.delete(id);
        }
        return Responses.json(200, Map.of("deleted", true));
    }

    @GetMapping("/api/artwork/{*id}")
    public HttpServer.Response artwork(@PathVariable("id") String id) throws Exception {
        return new HttpServer.Response(200, "image/jpeg", library.artwork(id))
                .header("Cache-Control", "private, max-age=3600");
    }

    @GetMapping("/api/audio/{*id}")
    public HttpServer.Response audio(HttpServer.Request request, @PathVariable("id") String id) throws Exception {
        Library.Audio item = library.get(id);
        Path file = library.file(id);
        long length = item.bytes(), start = 0, end = length - 1;
        String range = request.getHeader("Range");
        int status = 200;
        if (range != null) {
            if (!range.matches("bytes=\\d*-\\d*") || range.equals("bytes=-"))
                return rangeError(length);
            String[] parts = range.substring(6).split("-", -1);
            try {
                if (parts[0].isEmpty()) start = Math.max(0, length - Long.parseLong(parts[1]));
                else {
                    start = Long.parseLong(parts[0]);
                    if (!parts[1].isEmpty()) end = Math.min(end, Long.parseLong(parts[1]));
                }
            } catch (NumberFormatException error) { return rangeError(length); }
            if (start >= length || end < start) return rangeError(length);
            status = 206;
        }
        final long offset = start, count = end - start + 1;
        HttpServer.Response response = HttpServer.Response.stream(status, "audio/mpeg", out -> {
            try (var in = Files.newInputStream(file)) {
                in.skipNBytes(offset);
                byte[] buffer = new byte[65536]; long remaining = count;
                while (remaining > 0) {
                    int n = in.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                    if (n < 0) throw new EOFException("Library audio was truncated.");
                    out.write(buffer, 0, n); remaining -= n;
                }
            }
        }).header("Accept-Ranges", "bytes").header("Cache-Control", "no-store");
        if (status == 206) response.header("Content-Range", "bytes " + start + "-" + end + "/" + length);
        return response;
    }

    @RequestMapping(value = "/api/audio/{*id}", method = "HEAD")
    public HttpServer.Response headAudio(HttpServer.Request request, @PathVariable("id") String id) throws Exception {
        return audio(request, id);
    }

    private static HttpServer.Response rangeError(long length) {
        return HttpServer.Response.text(416, "Invalid audio range.").header("Content-Range", "bytes */" + length);
    }
}
