package dev.teggr.storybook.server;

import com.codename1.backend.HttpServer;
import com.codename1.backend.StaticFiles;
import dev.teggr.storybook.Protocol;
import java.io.*;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.util.*;

/** Full-JDK integrations intentionally make this a JVM-only Codename One backend. */
public final class Server implements AutoCloseable, HttpServer.Handler {
    private final Library library;
    private final MediaTools media;
    private final TonieService tonies;
    private final Credentials credentials;
    private final Jobs jobs;
    private final String token = UUID.randomUUID().toString();
    private final int port;
    private final HttpServer.Handler assets;
    private HttpServer server;

    Server(Path data, Path web, int port, MediaTools media, TonieService tonies) throws Exception {
        this.port = port; this.media = media; this.tonies = tonies;
        library = new Library(data); credentials = new Credentials(library.root);
        tonies.setCredentials(credentials); jobs = new Jobs(library, media, tonies);
        assets = Files.isRegularFile(web.resolve("index.html"))
                ? new StaticFiles(web.toAbsolutePath().toString(), "/", "index.html", "no-cache")
                : r -> HttpServer.Response.text(503, "Build the web application with cn1:backend-webapp, then restart the backend.");
    }
    void start() throws IOException { server = HttpServer.start("127.0.0.1", port, 64, 8, this); }
    public static void main(String[] args) throws Exception {
        Map<String, String> defaults = uploadDefaults(System.getenv());
        if (!defaults.isEmpty()) {
            runWithDefaults(args, defaults);
            return;
        }
        System.setProperty("log4j2.loggerContextFactory", "org.apache.logging.log4j.simple.SimpleLoggerContextFactory");
        int port = Integer.parseInt(MediaTools.env("PORT", "8080"));
        Path web = Path.of(System.getProperty("cn1.webapp.root",
                MediaTools.env("CN1_WEBAPP_ROOT", "target/webapp")));
        Server app = new Server(Path.of(MediaTools.env("STORYBOOK_DATA", "data")), web, port, new MediaTools(), new TonieService());
        app.start();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try { app.close(); } catch (Exception e) { System.err.println("Shutdown failed: " + e.getMessage()); }
        }));
        System.out.println("Storybook uploader: http://localhost:" + port + "/");
        System.out.println("MP3 library: " + app.library.root);
        app.server.awaitTermination();
    }
    static Map<String, String> uploadDefaults(Map<String, String> environment) {
        Map<String, String> defaults = new LinkedHashMap<>();
        for (String key : List.of("CN1_HTTP_MAX_SPOOLED_BODY_MB", "CN1_HTTP_MAX_UPLOAD_MB")) {
            String value = environment.get(key);
            if (value == null || value.isBlank()) defaults.put(key, "251");
            else {
                try {
                    if (Integer.parseInt(value.trim()) < 251) throw new NumberFormatException();
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException(key + " must be an integer of at least 251 for 250 MiB MP3 imports.", e);
                }
            }
        }
        return defaults;
    }
    private static void runWithDefaults(String[] args, Map<String, String> defaults) throws Exception {
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.addAll(ManagementFactory.getRuntimeMXBean().getInputArguments());
        command.add("-cp");
        command.add(System.getProperty("java.class.path"));
        command.add(Server.class.getName());
        command.addAll(Arrays.asList(args));
        ProcessBuilder builder = new ProcessBuilder(command).inheritIO();
        builder.environment().putAll(defaults);
        Process child = builder.start();
        Thread shutdown = new Thread(child::destroy, "storybook-child-shutdown");
        Runtime.getRuntime().addShutdownHook(shutdown);
        int exit;
        try { exit = child.waitFor(); }
        finally {
            child.destroy();
            try { Runtime.getRuntime().removeShutdownHook(shutdown); }
            catch (IllegalStateException ignored) { /* Shutdown is already in progress. */ }
        }
        if (exit != 0) System.exit(exit);
    }
    public HttpServer.Response handle(HttpServer.Request r) {
        try {
            checkOrigin(r);
            String path = r.getTarget().split("\\?", 2)[0], method = r.getMethod();
            HttpServer.Response response;
            if (!path.startsWith(Protocol.API)) {
                if (!method.equals("GET") && !method.equals("HEAD")) throw new Problem(405, "Method not allowed.");
                response = assets.handle(r);
            } else if (method.equals("GET") && path.equals("/api/config")) {
                response = json(200, Map.of("token", token, "maxImportBytes", MediaTools.MAX_BYTES,
                        "credentialsConfigured", credentials.configured()));
            } else if (method.equals("POST") && path.equals("/api/credentials")) {
                synchronized (jobs) {
                    if (jobs.busy()) throw new Problem(409, "Wait for the current job before changing credentials.");
                    Map<String, Object> values = body(r);
                    credentials.save(Json.text(values, "username"), Json.text(values, "password"));
                }
                response = json(200, Map.of("configured", true));
            } else if (method.equals("POST") && path.equals("/api/preview")) {
                response = json(200, media.preview(Json.text(body(r), "url")).view());
            } else if (method.equals("GET") && path.equals("/api/tonies")) {
                response = json(200, Map.of("items", tonies.list()));
            } else if (method.equals("POST") && path.equals("/api/tonies/delete-chapter")) {
                synchronized (jobs) {
                    if (jobs.busy()) throw new Problem(409, "Wait for the current job before deleting a chapter.");
                    Map<String, Object> values = body(r);
                    response = json(200, tonies.deleteChapter(Json.text(values, "tonie"),
                            Json.text(values, "revision"), Json.integer(values, "position")));
                }
            } else if (method.equals("GET") && path.equals("/api/library")) {
                response = json(200, Map.of("items", library.list(Objects.toString(r.queryParam("q"), ""),
                                Objects.toString(r.queryParam("sort"), "recent"))
                        .stream().map(Library.Audio::view).toList()));
            } else if (method.equals("POST") && path.equals("/api/library")) {
                response = importAudio(r);
            } else if (method.equals("DELETE") && path.startsWith("/api/library/")) {
                synchronized (jobs) {
                    if (jobs.busy()) throw new Problem(409, "Wait for the current job before deleting audio.");
                    library.delete(path.substring("/api/library/".length()));
                }
                response = json(200, Map.of("deleted", true));
            } else if ((method.equals("GET") || method.equals("HEAD")) && path.startsWith("/api/audio/")) {
                response = audio(r, path.substring("/api/audio/".length()));
            } else if (method.equals("GET") && path.startsWith("/api/artwork/")) {
                response = new HttpServer.Response(200, "image/jpeg",
                        library.artwork(path.substring("/api/artwork/".length())))
                        .header("Cache-Control", "private, max-age=3600");
            } else if (method.equals("GET") && path.equals("/api/jobs")) {
                response = json(200, Map.of("items", jobs.list()));
            } else if (method.equals("POST") && path.equals("/api/jobs")) {
                response = json(202, jobs.start(body(r)));
            } else if (method.equals("GET") && path.equals("/api/thumbnail")) {
                String id = r.queryParam("id");
                response = new HttpServer.Response(200, "image/jpeg", media.thumbnail(id))
                        .header("Cache-Control", "private, max-age=3600");
            } else throw new Problem(404, "Not found.");
            return response.header("X-Content-Type-Options", "nosniff")
                    .header("Referrer-Policy", "same-origin")
                    .header("X-Frame-Options", "DENY");
        } catch (Problem e) {
            return json(e.status, Map.of("error", e.getMessage()));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            System.err.println("Request failed: unexpected JSON from a backend service.");
            return json(502, Map.of("error", "A backend service returned an unexpected response."));
        } catch (IllegalArgumentException e) {
            return json(400, Map.of("error", "Malformed request."));
        } catch (Exception e) {
            System.err.println("Request failed: " + e.getClass().getName() + ": " + e.getMessage());
            String message = e instanceof IOException ? Objects.toString(e.getMessage(), "Media service request failed.")
                    : "The backend could not complete this request. Check its log.";
            return json(502, Map.of("error", message));
        }
    }
    private Map<String, Object> body(HttpServer.Request r) throws IOException {
        if (r.getBodyLength() > 16_384) throw new Problem(413, "Request is too large.");
        if (!Objects.toString(r.getHeader("Content-Type"), "").startsWith("application/json"))
            throw new Problem(415, "Expected application/json.");
        try { return Json.object(r.getBody()); }
        catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new Problem(400, "Malformed JSON request.");
        }
    }
    void checkOrigin(HttpServer.Request r) {
        String host = r.getHeader("Host");
        if (!Set.of("localhost:" + port, "127.0.0.1:" + port).contains(Objects.toString(host, "")))
            throw new Problem(403, "Use the localhost application address.");
        String origin = r.getHeader("Origin");
        if (origin != null && !origin.equals("http://" + host)) throw new Problem(403, "Cross-origin access is not allowed.");
        if (!Set.of("GET", "HEAD").contains(r.getMethod())
                && !token.equals(r.getHeader(Protocol.TOKEN_HEADER))) throw new Problem(403, "Reload the app to obtain a valid request token.");
        boolean navigation = "GET".equals(r.getMethod()) && !r.getTarget().startsWith(Protocol.API)
                && "navigate".equals(r.getHeader("Sec-Fetch-Mode"))
                && "document".equals(r.getHeader("Sec-Fetch-Dest"));
        if ("cross-site".equals(r.getHeader("Sec-Fetch-Site")) && !navigation)
            throw new Problem(403, "Cross-site access is not allowed.");
    }
    private HttpServer.Response importAudio(HttpServer.Request r) throws Exception {
        synchronized (jobs) {
            if (jobs.busy()) throw new Problem(409, "Wait for the current job before importing audio.");
            var part = r.getPart("file");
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
                return json(201, library.publish(mp3, title, media.probe(mp3), "import").view());
            } finally { MediaTools.clean(dir); }
        }
    }
    private HttpServer.Response audio(HttpServer.Request r, String id) throws Exception {
        Library.Audio item = library.get(id);
        Path file = library.file(id);
        long length = item.bytes(), start = 0, end = length - 1;
        String range = r.getHeader("Range");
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
            } catch (NumberFormatException e) { return rangeError(length); }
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
    private static HttpServer.Response rangeError(long length) {
        return HttpServer.Response.text(416, "Invalid audio range.").header("Content-Range", "bytes */" + length);
    }
    private static HttpServer.Response json(int code, Object data) {
        return HttpServer.Response.json(code, Json.write(data)).header("Cache-Control", "no-store");
    }
    public void close() throws Exception {
        if (server != null) server.stop();
        jobs.close(); library.close();
    }
}
