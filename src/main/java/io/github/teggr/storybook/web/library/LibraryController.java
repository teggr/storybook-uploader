package io.github.teggr.storybook.web.library;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import jakarta.servlet.http.HttpServletRequest;
import io.github.teggr.storybook.library.Audio;
import io.github.teggr.storybook.library.internal.LibraryService;

import java.io.EOFException;
import java.nio.file.Files;
import java.nio.file.Path;

@RestController
public class LibraryController {
    private final LibraryService library;

    public LibraryController(LibraryService library) {
        this.library = library;
    }

    @GetMapping("/library/media/artwork/{*id}")
    public ResponseEntity<byte[]> artwork(@PathVariable("id") String id) throws Exception {
        return ResponseEntity.ok().header("Content-Type", "image/jpeg")
                .header("Cache-Control", "private, max-age=3600").body(library.artwork(pathId(id)));
    }

    @GetMapping("/library/media/audio/{*id}")
    public ResponseEntity<StreamingResponseBody> audio(HttpServletRequest request, @PathVariable("id") String id) throws Exception {
        id = pathId(id);
        Audio item = library.get(id);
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

    @RequestMapping(value = "/library/media/audio/{*id}", method = RequestMethod.HEAD)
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
