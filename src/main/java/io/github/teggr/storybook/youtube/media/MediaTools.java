package io.github.teggr.storybook.youtube.media;

import io.github.teggr.storybook.utils.Values;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.youtube.PreviewView;

import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Service
public class MediaTools {
    public static final long MAX_BYTES = 250L * 1024 * 1024;
    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final Set<Process> ACTIVE = ConcurrentHashMap.newKeySet();
    private static final Map<Thread, Process> BY_THREAD = new ConcurrentHashMap<>();
    private final String downloader, ffmpeg, ffprobe;
    private final ObjectMapper mapper;
    private static final ScheduledExecutorService WATCHDOG = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "media-timeout"); t.setDaemon(true); return t;
    });

  public   record Preview(String id, String url, String title, String creator, double duration) {
        public PreviewView view() {
            return new PreviewView(id, url, title, creator, duration, "/api/thumbnail?id=" + id);
        }
    }
 public    interface Progress { void update(String stage, int percent); }

   public  MediaTools(ObjectMapper mapper) {
        this.mapper = mapper;
        downloader = env("YT_DLP", "yt-dlp");
        ffmpeg = env("FFMPEG", "ffmpeg");
        ffprobe = env("FFPROBE", "ffprobe");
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
   public  static String env(String key, String fallback) {
        String s = System.getenv(key);
        return s == null || s.isBlank() ? fallback : s;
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
        String output = run(List.of(downloader, "--no-playlist", "--skip-download", "--dump-single-json",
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
    public Path download(Preview preview, Path staging, Progress progress) throws Exception {
        progress.update("DOWNLOADING", -1);
        run(List.of(downloader, "--no-playlist", "--no-warnings", "--newline", "--encoding", "utf-8",
                "--max-filesize", Long.toString(MAX_BYTES), "--progress", "--progress-template",
                "download:download:%(progress._percent_str)s", "-f", "bestaudio",
                "-o", staging.resolve("source.%(ext)s").toString(), "--", preview.url()),
                Duration.ofMinutes(30), line -> {
                    if (line.startsWith("download:")) {
                        try { progress.update("DOWNLOADING", Math.min(100,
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
        progress.update("CONVERTING", -1);
        run(List.of(ffmpeg, "-nostdin", "-hide_banner", "-loglevel", "error", "-i", source.toString(),
                "-vn", "-codec:a", "libmp3lame", "-q:a", "2", "-progress", "pipe:1", "-nostats", mp3.toString()),
                Duration.ofMinutes(30), line -> {
                    if (line.startsWith("out_time_us=")) {
                        try { progress.update("CONVERTING", Math.min(99,
                                (int) (Long.parseLong(line.substring(12)) / 10000.0 / preview.duration()))); }
                        catch (NumberFormatException ignored) { /* ffmpeg reports N/A before a timestamp exists. */ }
                    }
                });
        return mp3;
    }
   public  double probe(Path file) throws Exception {
        if (!Files.isRegularFile(file) || Files.size(file) == 0 || Files.size(file) > MAX_BYTES)
            throw new Problem(400, "Audio must be a non-empty MP3 no larger than 250 MiB.");
        var info = mapper.readTree(run(List.of(ffprobe, "-v", "error", "-show_entries",
                "format=duration,format_name:stream=codec_name,codec_type", "-of", "json", file.toString()),
                Duration.ofSeconds(30), line -> {}));
        if (!"mp3".equals(info.path("format").path("format_name").asText()))
            throw new Problem(400, "The selected file is not an MP3 file.");
        boolean audio = false;
        for (var stream : info.path("streams")) {
            if ("audio".equals(stream.path("codec_type").asText())) {
                if (!"mp3".equals(stream.path("codec_name").asText()))
                    throw new Problem(400, "The selected file is not MP3 audio.");
                audio = true;
            }
        }
        double duration = info.path("format").path("duration").asDouble();
        if (!audio || !Double.isFinite(duration) || duration <= 0)
            throw new Problem(400, "Could not determine a valid MP3 duration.");
        return duration;
    }
    public static String run(List<String> command, Duration timeout, Consumer<String> progress) throws Exception {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Media operation interrupted");
        Process process;
        try { process = new ProcessBuilder(command).redirectErrorStream(true).start(); }
        catch (IOException e) { throw new IOException("Could not run " + Path.of(command.get(0)).getFileName()
                + ". Install it or configure its executable path.", e); }
        ACTIVE.add(process);
        BY_THREAD.put(Thread.currentThread(), process);
        if (Thread.currentThread().isInterrupted()) terminate(process);
        var expired = new java.util.concurrent.atomic.AtomicBoolean();
        var alarm = WATCHDOG.schedule(() -> { expired.set(true); terminate(process); },
                timeout.toMillis(), TimeUnit.MILLISECONDS);
        StringBuilder output = new StringBuilder();
        try {
            try (var reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    progress.accept(line);
                    if (output.length() + line.length() > 2_000_000) throw new IOException("Media tool output exceeded its limit.");
                    output.append(line).append('\n');
                }
            }
            int code = process.waitFor();
            if (expired.get()) throw new IOException("Media operation timed out.");
            if (code != 0) {
                String tail = output.substring(Math.max(0, output.length() - 1500)).strip();
                throw new IOException(Path.of(command.get(0)).getFileName() + " failed (" + code + "): " + tail);
            }
            return output.toString();
        } finally { alarm.cancel(false); if (process.isAlive()) terminate(process); ACTIVE.remove(process); BY_THREAD.remove(Thread.currentThread(), process); }
    }
   public  static void stopAll() { for (Process p : ACTIVE) terminate(p); }
    public static void stopFor(Thread thread) {
        Process process = BY_THREAD.get(thread);
        if (process != null) terminate(process);
    }
    private static void terminate(Process p) {
        p.descendants().forEach(ProcessHandle::destroyForcibly);
        p.destroyForcibly();
    }
    public static void clean(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (var paths = Files.walk(dir)) {
            for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }
}
