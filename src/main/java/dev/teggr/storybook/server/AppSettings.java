package dev.teggr.storybook.server;

import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

@Component
final class AppSettings {
    final int port;
    final Path data;
    final long maxFileBytes;
    final long maxRequestBytes;

    AppSettings(Environment env) {
        port = Integer.parseInt(value(env, "8080", "server.port", "PORT"));
        Path cwd = Path.of("").toAbsolutePath();
        Path module = Files.isRegularFile(cwd.resolve("pom.xml")) && Files.isRegularFile(cwd.resolve("mvnw"))
                ? cwd.resolve("backend") : cwd;
        data = Path.of(value(env, module.resolve("data").toString(), "storybook.data", "STORYBOOK_DATA")).toAbsolutePath();
        maxFileBytes = size(env, MediaTools.MAX_BYTES, "spring.servlet.multipart.max-file-size");
        maxRequestBytes = size(env, 251L * 1024 * 1024, "spring.servlet.multipart.max-request-size");
        if (maxFileBytes < MediaTools.MAX_BYTES || maxRequestBytes < 251L * 1024 * 1024)
            throw new IllegalArgumentException("Multipart limits must allow a 250 MiB file and at least a 251 MiB request.");
    }

    private static long size(Environment env, long fallback, String key) {
        String value = env.getProperty(key);
        return value == null ? fallback : DataSize.parse(value).toBytes();
    }

    private static String value(Environment env, String fallback, String... keys) {
        for (String key : keys) {
            String value = env.getProperty(key);
            if (value != null && !value.isBlank()) return value;
        }
        return fallback;
    }
}
