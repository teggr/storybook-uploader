package dev.teggr.storybook.server;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

@Component
final class AppSettings {
    final int port;
    final InetAddress address;
    final Path data;
    final Path web;
    final long maxFileBytes;
    final long maxRequestBytes;

    AppSettings(Environment env) throws UnknownHostException {
        port = Integer.parseInt(value(env, "8080", "server.port", "PORT", "cn1.server.port", "CN1_SERVER_PORT"));
        String bind = value(env, "127.0.0.1", "server.address", "cn1.server.address", "CN1_SERVER_ADDRESS");
        boolean container = Boolean.parseBoolean(value(env, "false", "storybook.container", "STORYBOOK_CONTAINER"));
        if (!"127.0.0.1".equals(bind) && !(container && "0.0.0.0".equals(bind)))
            throw new IllegalStateException("The Storybook backend must listen on 127.0.0.1, or on 0.0.0.0 in explicit container mode.");
        address = InetAddress.getByName(bind);
        Path cwd = Path.of("").toAbsolutePath();
        Path module = Files.isRegularFile(cwd.resolve("backend").resolve("pom.xml")) ? cwd.resolve("backend") : cwd;
        data = Path.of(value(env, module.resolve("data").toString(), "storybook.data", "STORYBOOK_DATA")).toAbsolutePath();
        String webRoot = value(env, "", "storybook.web-root", "STORYBOOK_WEB_ROOT", "cn1.webapp.root", "CN1_WEBAPP_ROOT");
        web = webRoot.isBlank() ? null : Path.of(webRoot).toAbsolutePath();
        maxFileBytes = size(env, MediaTools.MAX_BYTES, "spring.servlet.multipart.max-file-size");
        long legacy = legacyLimit(env, "CN1_HTTP_MAX_UPLOAD_MB");
        legacyLimit(env, "CN1_HTTP_MAX_SPOOLED_BODY_MB");
        maxRequestBytes = size(env, legacy, "spring.servlet.multipart.max-request-size");
        if (maxFileBytes < MediaTools.MAX_BYTES || maxRequestBytes < 251L * 1024 * 1024)
            throw new IllegalArgumentException("Multipart limits must allow a 250 MiB file and at least a 251 MiB request.");
    }

    private static long size(Environment env, long fallback, String key) {
        String value = env.getProperty(key);
        return value == null ? fallback : DataSize.parse(value).toBytes();
    }

    private static long legacyLimit(Environment env, String key) {
        String value = env.getProperty(key);
        try {
            long mb = value == null || value.isBlank() ? 251 : Long.parseLong(value.trim());
            if (mb < 251) throw new NumberFormatException();
            return Math.multiplyExact(mb, 1024L * 1024);
        } catch (NumberFormatException | ArithmeticException error) {
            throw new IllegalArgumentException(key + " must be an integer of at least 251 for 250 MiB MP3 imports.", error);
        }
    }

    private static String value(Environment env, String fallback, String... keys) {
        for (String key : keys) {
            String value = env.getProperty(key);
            if (value != null && !value.isBlank()) return value;
        }
        return fallback;
    }
}
