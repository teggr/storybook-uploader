package dev.teggr.storybook.server;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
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
    final Set<String> allowedHosts;
    final String appOrigin;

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
        allowedHosts = allowedHosts(value(env, "", "storybook.allowed-hosts", "STORYBOOK_ALLOWED_HOSTS"));
        String origin = value(env, "", "storybook.app-origin", "STORYBOOK_APP_ORIGIN");
        appOrigin = origin.isEmpty() ? null : appOrigin(origin);
    }

    static String appOrigin(String value) {
        try {
            URI uri = URI.create(value);
            if (!Set.of("http", "https").contains(uri.getScheme()) || uri.getHost() == null
                    || uri.getUserInfo() != null || uri.getRawPath() == null || !uri.getRawPath().isEmpty()
                    || uri.getRawQuery() != null || uri.getRawFragment() != null || uri.getPort() > 65535
                    || uri.getPort() == 0 || !value.equals(uri.getScheme() + "://" + uri.getRawAuthority()))
                throw new IllegalArgumentException();
            return value;
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("STORYBOOK_APP_ORIGIN must be an HTTP(S) origin without a path.");
        }
    }

    // Extra exact Host header values (e.g. a reverse-proxy hostname) accepted alongside localhost.
    static Set<String> allowedHosts(String value) {
        Set<String> hosts = new LinkedHashSet<>();
        for (String entry : value.split(",")) {
            String host = entry.trim().toLowerCase(Locale.ROOT);
            if (host.isEmpty()) continue;
            if (!host.matches("[a-z0-9]([a-z0-9.-]*[a-z0-9])?(:[0-9]{1,5})?"))
                throw new IllegalArgumentException("STORYBOOK_ALLOWED_HOSTS entries must be host names, optionally with a port: " + entry);
            hosts.add(host);
        }
        return Set.copyOf(hosts);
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
