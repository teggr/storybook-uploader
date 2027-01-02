///usr/bin/env jbang "$0" "$@" ; exit $?
//JAVA 17+
//DEPS tools.jackson.core:jackson-databind:3.1.8

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.net.URI;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Moves a storybook-uploader library between services in two separate phases.
 *
 *   jbang scripts/StorybookMigrate.java export http://localhost:8080 ./storybook-export
 *   jbang scripts/StorybookMigrate.java import http://xps-homelab ./storybook-export [--dry-run]
 *
 * Export only reads from the source service. Import only adds items to the target (existing IDs are
 * skipped) and never deletes anything, so both phases can be repeated safely. Tonie credentials are
 * not exported; enter them in the target application afterwards.
 */
public class StorybookMigrate {
    static final String FORMAT = "storybook-library-export/1";
    static final ObjectMapper JSON = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();
    static final CookieManager COOKIES = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
    static final HttpClient HTTP = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .cookieHandler(COOKIES).followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(15)).build();
    static final HexFormat HEX = HexFormat.of();

    public static void main(String[] args) throws Exception {
        List<String> positional = new ArrayList<>();
        boolean dryRun = false;
        for (String arg : args) {
            if (arg.equals("--dry-run")) dryRun = true; else positional.add(arg);
        }
        if (positional.size() != 3 || !List.of("export", "import").contains(positional.get(0))
                || (dryRun && !positional.get(0).equals("import"))) {
            System.err.println("""
                    Usage:
                      StorybookMigrate.java export <source-url> <export-dir>
                      StorybookMigrate.java import <target-url> <export-dir> [--dry-run]""");
            System.exit(2);
        }
        String base = positional.get(1).replaceAll("/+$", "");
        Path dir = Path.of(positional.get(2)).toAbsolutePath().normalize();
        int failures;
        try {
            authenticate(base);
            failures = positional.get(0).equals("export") ? export(base, dir) : importLibrary(base, dir, dryRun);
        } catch (Exception e) {
            System.err.println("ERROR: " + (e.getMessage() != null ? e.getMessage() : e));
            failures = 1;
        }
        System.exit(failures == 0 ? 0 : 1);
    }

    // ---- Phase 1: export (read-only against the source service) ----

    static int export(String base, Path dir) throws Exception {
        Path audioDir = Files.createDirectories(dir.resolve("audio"));
        Path artworkDir = Files.createDirectories(dir.resolve("artwork"));
        JsonNode items = getJson(base + "/api/library").path("items");
        System.out.println("Exporting " + items.size() + " item(s) from " + base + " to " + dir);
        ArrayNode manifestItems = JSON.createArrayNode();
        int failures = 0, index = 0;
        for (JsonNode item : items) {
            index++;
            String id = item.path("id").asText(), title = item.path("title").asText();
            long bytes = item.path("bytes").asLong();
            try {
                requireUuid(id);
                Path mp3 = audioDir.resolve(id + ".mp3");
                String sha;
                if (Files.isRegularFile(mp3) && Files.size(mp3) == bytes) {
                    sha = sha256(mp3);
                    System.out.printf("[%d/%d] %s - already exported%n", index, items.size(), title);
                } else {
                    System.out.printf("[%d/%d] %s (%s)%n", index, items.size(), title, size(bytes));
                    sha = download(base + "/api/audio/" + id, mp3, bytes);
                }
                boolean artwork = !item.path("artwork").asText().isEmpty();
                if (artwork) download(base + "/api/artwork/" + id, artworkDir.resolve(id + ".jpg"), -1);
                ObjectNode entry = JSON.createObjectNode();
                entry.put("id", id).put("title", title).put("duration", item.path("duration").asDouble())
                        .put("bytes", bytes).put("created", item.path("created").asText())
                        .put("source", item.path("source").asText()).put("creator", item.path("creator").asText())
                        .put("sha256", sha).put("artwork", artwork);
                manifestItems.add(entry);
            } catch (Exception e) {
                failures++;
                System.err.println("  FAILED " + id + ": " + e.getMessage());
            }
        }
        ObjectNode manifest = JSON.createObjectNode();
        manifest.put("format", FORMAT).put("exportedAt", Instant.now().toString()).put("source", base);
        manifest.set("items", manifestItems);
        Path temp = dir.resolve("manifest.json.tmp");
        Files.writeString(temp, JSON.writeValueAsString(manifest), StandardCharsets.UTF_8);
        Files.move(temp, dir.resolve("manifest.json"), StandardCopyOption.REPLACE_EXISTING);
        System.out.printf("Export finished: %d exported, %d failed. Manifest: %s%n", manifestItems.size(), failures,
                dir.resolve("manifest.json"));
        if (failures > 0) System.err.println("Re-run the export to retry failed items; completed files are kept.");
        return failures;
    }

    /** Downloads to a .part file, verifies the size when known, and returns the SHA-256 of the content. */
    static String download(String url, Path target, long expectedBytes) throws Exception {
        HttpResponse<InputStream> response = HTTP.send(HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMinutes(30)).GET().build(), BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode() + " from " + url);
            Path part = target.resolveSibling(target.getFileName() + ".part");
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            long total;
            try (var in = new DigestInputStream(body, digest)) {
                total = Files.copy(in, part, StandardCopyOption.REPLACE_EXISTING);
            }
            if (expectedBytes >= 0 && total != expectedBytes) {
                Files.deleteIfExists(part);
                throw new IOException("Downloaded " + total + " bytes but expected " + expectedBytes);
            }
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            return HEX.formatHex(digest.digest());
        }
    }

    // ---- Phase 2: import (additive against the target service) ----

    static int importLibrary(String base, Path dir, boolean dryRun) throws Exception {
        Path manifestFile = dir.resolve("manifest.json");
        if (!Files.isRegularFile(manifestFile)) throw new IOException("No manifest.json in " + dir + ". Run the export first.");
        JsonNode manifest = JSON.readTree(Files.readString(manifestFile, StandardCharsets.UTF_8));
        if (!FORMAT.equals(manifest.path("format").asText())) throw new IOException("Unsupported export format.");
        JsonNode items = manifest.path("items");

        System.out.println("Checking " + items.size() + " exported item(s) in " + dir);
        for (JsonNode item : items) {
            String id = item.path("id").asText();
            requireUuid(id);
            Path mp3 = dir.resolve("audio").resolve(id + ".mp3");
            if (!Files.isRegularFile(mp3) || Files.size(mp3) != item.path("bytes").asLong()
                    || !sha256(mp3).equals(item.path("sha256").asText()))
                throw new IOException("Export is incomplete or corrupt for " + id + " (" + item.path("title").asText()
                        + "). Re-run the export.");
            if (item.path("artwork").asBoolean() && !Files.isRegularFile(dir.resolve("artwork").resolve(id + ".jpg")))
                throw new IOException("Artwork is missing for " + id + ". Re-run the export.");
        }

        Map<String, Long> existing = listLibrary(base);
        String[] token = {getJson(base + "/api/config").path("token").asText()};
        int added = 0, skipped = 0, failures = 0, index = 0;
        for (JsonNode item : items) {
            index++;
            String id = item.path("id").asText(), title = item.path("title").asText();
            String label = String.format("[%d/%d] %s (%s)", index, items.size(), title, size(item.path("bytes").asLong()));
            if (existing.containsKey(id)) {
                System.out.println(label + " - already on target, skipped");
                skipped++;
            } else if (dryRun) {
                System.out.println(label + " - would import");
                added++;
            } else {
                System.out.println(label);
                try {
                    if (upload(base, token, dir, item)) added++; else skipped++;
                } catch (Exception e) {
                    failures++;
                    System.err.println("  FAILED " + id + ": " + e.getMessage());
                }
            }
        }

        if (!dryRun) {
            Map<String, Long> after = listLibrary(base);
            for (JsonNode item : items) {
                Long bytes = after.get(item.path("id").asText());
                if (bytes == null || bytes != item.path("bytes").asLong()) {
                    failures++;
                    System.err.println("VERIFY FAILED " + item.path("id").asText() + " (" + item.path("title").asText() + ")");
                }
            }
        }
        System.out.printf("%s: %d %s, %d skipped, %d failed.%n", dryRun ? "Dry run" : "Import finished", added,
                dryRun ? "would be imported" : "imported", skipped, failures);
        if (!dryRun && failures == 0)
            System.out.println("All items verified on the target. Enter your Tonie credentials in the target application if you have not already.");
        return failures;
    }

    /** Returns true when imported and false when the target already had the ID. */
    static boolean upload(String base, String[] token, Path dir, JsonNode item) throws Exception {
        String id = item.path("id").asText();
        Path mp3 = dir.resolve("audio").resolve(id + ".mp3");
        Path artwork = item.path("artwork").asBoolean() ? dir.resolve("artwork").resolve(id + ".jpg") : null;
        Exception last = null;
        for (int attempt = 1; attempt <= 5; attempt++) {
            HttpResponse<String> response;
            try {
                response = HTTP.send(restoreRequest(base, token[0], item, mp3, artwork), BodyHandlers.ofString());
            } catch (IOException e) {
                last = e;
                System.err.println("  attempt " + attempt + " failed: " + e.getMessage());
                Thread.sleep(3000L * attempt);
                continue;
            }
            String error = JSON.readTree(response.body().isBlank() ? "{}" : response.body()).path("error").asText(response.body());
            int status = response.statusCode();
            if (status == 201) return true;
            if (status == 409 && error.contains("already in the library")) return false;
            if (status == 409) {
                System.out.println("  target is busy with another job; waiting...");
                Thread.sleep(5000);
                continue;
            }
            if (status == 403) token[0] = getJson(base + "/api/config").path("token").asText();
            if (status >= 500 || status == 403) {
                last = new IOException("HTTP " + status + ": " + error);
                Thread.sleep(3000L * attempt);
                continue;
            }
            throw new IOException("HTTP " + status + ": " + error);
        }
        throw last != null ? last : new IOException("The target stayed busy.");
    }

    /** Streams a multipart request whose exact length is known, so the MP3 is never held in memory. */
    static HttpRequest restoreRequest(String base, String token, JsonNode item, Path mp3, Path artwork) throws IOException {
        String boundary = "storybook" + UUID.randomUUID().toString().replace("-", "");
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        for (String field : List.of("id", "title", "created", "source", "creator"))
            writeText(head, boundary, field, item.path(field).asText());
        write(head, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                + item.path("id").asText() + ".mp3\"\r\nContent-Type: audio/mpeg\r\n\r\n");
        ByteArrayOutputStream tail = new ByteArrayOutputStream();
        write(tail, "\r\n");
        if (artwork != null) {
            write(tail, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"artwork\"; filename=\"artwork.jpg\"\r\n"
                    + "Content-Type: image/jpeg\r\n\r\n");
            tail.write(Files.readAllBytes(artwork));
            write(tail, "\r\n");
        }
        write(tail, "--" + boundary + "--\r\n");
        byte[] headBytes = head.toByteArray(), tailBytes = tail.toByteArray();
        long length = headBytes.length + Files.size(mp3) + tailBytes.length;
        return HttpRequest.newBuilder(URI.create(base + "/api/library/restore"))
                .timeout(Duration.ofMinutes(30))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .header(csrfHeader, token)
                .POST(BodyPublishers.fromPublisher(BodyPublishers.ofInputStream(() -> {
                    try {
                        return new SequenceInputStream(new SequenceInputStream(new ByteArrayInputStream(headBytes),
                                Files.newInputStream(mp3)), new ByteArrayInputStream(tailBytes));
                    } catch (IOException e) { throw new java.io.UncheckedIOException(e); }
                }), length)).build();
    }

    // ---- Helpers ----

    static String csrfHeader = "X-CSRF-TOKEN";

    static void authenticate(String base) throws Exception {
        HttpResponse<String> api = HTTP.send(HttpRequest.newBuilder(URI.create(base + "/api/config"))
                .timeout(Duration.ofSeconds(60)).GET().build(), BodyHandlers.ofString());
        if (api.statusCode() == 200) {
            csrfHeader = "X-Storybook-Token";
            return;
        }
        if (api.statusCode() != 401)
            throw new IOException("HTTP " + api.statusCode() + " checking authentication at " + base + ".");

        HttpResponse<String> page = HTTP.send(HttpRequest.newBuilder(URI.create(base + "/login"))
                .timeout(Duration.ofSeconds(60)).GET().build(), BodyHandlers.ofString());
        if (page.statusCode() != 200) throw new IOException("Could not load the login page from " + base + ".");
        var csrfInput = Pattern.compile("<input\\b(?=[^>]*\\bname=\"_csrf\")[^>]*>").matcher(page.body());
        if (!csrfInput.find()) throw new IOException("The login page did not contain a CSRF token.");
        var csrf = Pattern.compile("\\bvalue=\"([^\"]+)\"").matcher(csrfInput.group());
        if (!csrf.find()) throw new IOException("The login page did not contain a CSRF token value.");
        String username = environment("SPRING_SECURITY_USER_NAME", "articulate");
        String password = environment("SPRING_SECURITY_USER_PASSWORD", "change-me");
        String form = "username=" + URLEncoder.encode(username, StandardCharsets.UTF_8)
                + "&password=" + URLEncoder.encode(password, StandardCharsets.UTF_8)
                + "&_csrf=" + URLEncoder.encode(csrf.group(1), StandardCharsets.UTF_8);
        HttpResponse<String> login = HTTP.send(HttpRequest.newBuilder(URI.create(base + "/login"))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(BodyPublishers.ofString(form)).build(), BodyHandlers.ofString());
        String location = login.headers().firstValue("Location").orElse("");
        if (login.statusCode() != 302 || location.contains("/login?error=true"))
            throw new IOException("Login failed; check SPRING_SECURITY_USER_NAME and SPRING_SECURITY_USER_PASSWORD.");
    }

    private static String environment(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }

    static Map<String, Long> listLibrary(String base) throws Exception {
        Map<String, Long> result = new HashMap<>();
        for (JsonNode item : getJson(base + "/api/library").path("items"))
            result.put(item.path("id").asText(), item.path("bytes").asLong());
        return result;
    }

    static JsonNode getJson(String url) throws Exception {
        HttpResponse<String> response = HTTP.send(HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(60)).GET().build(), BodyHandlers.ofString());
        if (response.statusCode() != 200)
            throw new IOException("HTTP " + response.statusCode() + " from " + url + ": " + response.body());
        return JSON.readTree(response.body());
    }

    static void writeText(ByteArrayOutputStream out, String boundary, String name, String value) throws IOException {
        write(out, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name
                + "\"\r\nContent-Type: text/plain; charset=UTF-8\r\n\r\n");
        write(out, value);
        write(out, "\r\n");
    }

    static void write(ByteArrayOutputStream out, String text) throws IOException {
        out.write(text.getBytes(StandardCharsets.UTF_8));
    }

    static String sha256(Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (var in = new DigestInputStream(Files.newInputStream(file), digest)) {
            in.transferTo(java.io.OutputStream.nullOutputStream());
        }
        return HEX.formatHex(digest.digest());
    }

    static void requireUuid(String id) {
        try { UUID.fromString(id); } catch (IllegalArgumentException e) { throw new IllegalArgumentException("Invalid audio ID: " + id); }
    }

    static String size(long bytes) {
        return bytes < 1048576 ? String.format("%.1f KiB", bytes / 1024.0) : String.format("%.1f MiB", bytes / 1048576.0);
    }
}
