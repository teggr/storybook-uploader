package io.github.teggr.storybook.youtube.media;

import io.github.teggr.storybook.utils.Values;
import io.github.teggr.storybook.utils.media.Mp3Audio;
import io.github.teggr.storybook.utils.process.ProcessRunner;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.youtube.PreviewView;

import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Service
public class MediaTools {
    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    private final String downloader, ffmpeg;
    private final ObjectMapper mapper;

  public   record Preview(String id, String url, String title, String creator, double duration) {
        public PreviewView view() {
            return new PreviewView(id, url, title, creator, duration, "/api/thumbnail?id=" + id);
        }
    }
   public  MediaTools(ObjectMapper mapper) {
        this.mapper = mapper;
        downloader = Values.env("YT_DLP", "yt-dlp");
        ffmpeg = Values.env("FFMPEG", "ffmpeg");
    }
   public  byte[] thumbnail(String id) throws IOException, InterruptedException {
        videoId("https://youtu.be/" + id);
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        var request = HttpRequest.newBuilder(URI.create("https://i.ytimg.com/vi/" + id + "/hqdefault.jpg"))
                .timeout(Duration.ofSeconds(15)).build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (var in = response.body()) {
            if (response.statusCode() != 200) throw new IOException("Video artwork is unavailable.");
            byte[] bytes = in.readNBytes(2_000_001);
            if (bytes.length > 2_000_000) throw new IOException("Video artwork exceeded its size limit.");
            validateThumbnail(bytes);
            return bytes;
        }
    }
    public static void validateThumbnail(byte[] bytes) throws IOException {
        if (bytes.length < 4 || (bytes[0] & 255) != 0xff || (bytes[1] & 255) != 0xd8
                || (bytes[bytes.length - 2] & 255) != 0xff || (bytes[bytes.length - 1] & 255) != 0xd9)
            throw new IOException("Video artwork is not a complete JPEG image.");
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReadersByFormatName("JPEG");
            if (!readers.hasNext()) throw new IOException("JPEG artwork cannot be decoded.");
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || width > 4096 || height > 4096)
                    throw new IOException("Video artwork dimensions are invalid.");
                if (reader.read(0) == null) throw new IOException("JPEG artwork cannot be decoded.");
            } finally { reader.dispose(); }
        }
    }
    public static String videoId(String input) {
        try {
            URI u = URI.create(input.trim());
            if (!Set.of("https", "http").contains(u.getScheme()) || u.getUserInfo() != null
                    || u.getPort() != -1) throw new IllegalArgumentException();
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
            String path = u.getPath(), id = null;
            if (Set.of("youtu.be", "www.youtu.be").contains(host) && path.length() > 1)
                id = path.substring(1);
            else if (Set.of("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com").contains(host)) {
                if ("/watch".equals(path) && u.getRawQuery() != null) {
                    for (String p : u.getRawQuery().split("&"))
                        if (p.startsWith("v=")) id = p.substring(2);
                } else if (path.matches("/(shorts|live|embed)/[^/]+")) id = path.substring(path.lastIndexOf('/') + 1);
            }
            if (id == null || !VIDEO_ID.matcher(id).matches()) throw new IllegalArgumentException();
            return id;
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new Problem(400, "Enter a YouTube video link (watch, shorts or youtu.be), not a playlist.");
        }
    }
   public  Preview preview(String url) throws Exception {
        String id = videoId(url);
        String canonical = "https://www.youtube.com/watch?v=" + id;
        String output = ProcessRunner.run(List.of(downloader, "--no-playlist", "--skip-download", "--dump-single-json",
                "--no-warnings", "--encoding", "utf-8", "--", canonical), Duration.ofMinutes(2), line -> {});
        Map<String, Object> info = mapper.readValue(output.strip(), new TypeReference<Map<String, Object>>() {});
        if (Boolean.TRUE.equals(info.get("is_live"))) throw new Problem(400, "Live streams are not supported.");
        Object duration = info.get("duration");
        if (!(duration instanceof Number n) || !Double.isFinite(n.doubleValue()) || n.doubleValue() <= 0)
            throw new Problem(400, "The video has no known finite duration.");
        String title = Values.text(info, "title");
        if (title.isBlank()) throw new IOException("YouTube returned no video title.");
        return new Preview(id, canonical, title, Values.text(info, "uploader"), n.doubleValue());
    }
    public Path download(Preview preview, Path staging, BiConsumer<String, Integer> progress) throws Exception {
        progress.accept("DOWNLOADING", -1);
        ProcessRunner.run(List.of(downloader, "--no-playlist", "--no-warnings", "--newline", "--encoding", "utf-8",
                "--max-filesize", Long.toString(Mp3Audio.MAX_BYTES), "--progress", "--progress-template",
                "download:download:%(progress._percent_str)s", "-f", "bestaudio",
                "-o", staging.resolve("source.%(ext)s").toString(), "--", preview.url()),
                Duration.ofMinutes(30), line -> {
                    if (line.startsWith("download:")) {
                        try { progress.accept("DOWNLOADING", Math.min(100,
                                (int) Double.parseDouble(line.substring(9).replace("%", "").trim()))); }
                        catch (NumberFormatException ignored) { /* yt-dlp can report NA before its first byte. */ }
                    }
                });
        Path source;
        try (var paths = Files.list(staging)) {
            source = paths.filter(p -> p.getFileName().toString().startsWith("source."))
                    .filter(p -> !p.toString().endsWith(".part")).findFirst()
                    .orElseThrow(() -> new IOException("yt-dlp did not produce an audio file."));
        }
        Path mp3 = staging.resolve("audio.mp3");
        progress.accept("CONVERTING", -1);
        ProcessRunner.run(List.of(ffmpeg, "-nostdin", "-hide_banner", "-loglevel", "error", "-i", source.toString(),
                "-vn", "-codec:a", "libmp3lame", "-q:a", "2", "-progress", "pipe:1", "-nostats", mp3.toString()),
                Duration.ofMinutes(30), line -> {
                    if (line.startsWith("out_time_us=")) {
                        try { progress.accept("CONVERTING", Math.min(99,
                                (int) (Long.parseLong(line.substring(12)) / 10000.0 / preview.duration()))); }
                        catch (NumberFormatException ignored) { /* ffmpeg reports N/A before a timestamp exists. */ }
                    }
                });
        return mp3;
    }
}
