package dev.teggr.storybook.server;

import com.codename1.backend.Config;
import com.codename1.backend.HttpServer;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.security.FilterChain;
import com.codename1.backend.security.SecurityFilter;
import dev.teggr.storybook.Protocol;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Component
public class LocalSecurity implements SecurityFilter {
    private static final String WEBAPP_MISSING =
            "Build the web application with cn1:backend-webapp, then restart the backend.";
    private final String token = UUID.randomUUID().toString();
    private final int port;
    private final boolean webAvailable;

    @Autowired
    public LocalSecurity(Config config) throws IOException {
        this(config.getInt("cn1.server.port", 8080),
                Path.of(config.get("cn1.webapp.root", "webapp")));
        String address = config.get("cn1.server.address", "127.0.0.1");
        boolean container = config.getBoolean("storybook.container", false);
        if (!"127.0.0.1".equals(address) && !(container && "0.0.0.0".equals(address)))
            throw new IllegalStateException("The Storybook backend must listen on 127.0.0.1, or on 0.0.0.0 in explicit container mode.");
    }

    LocalSecurity(int port, Path web) {
        this.port = port;
        this.webAvailable = Files.isRegularFile(web.resolve("index.html"));
    }

    String token() { return token; }

    @Override
    public HttpServer.Response doFilter(HttpServer.Request request, FilterChain chain) throws Exception {
        try {
            checkOrigin(request);
            String path = request.getTarget().split("\\?", 2)[0];
            if (!path.startsWith(Protocol.API)) {
                if (!Set.of("GET", "HEAD").contains(request.getMethod()))
                    throw new Problem(405, "Method not allowed.");
                if (!webAvailable) return headers(HttpServer.Response.text(503, WEBAPP_MISSING));
            }
            HttpServer.Response response = chain.doFilter(request);
            if (path.startsWith(Protocol.API) && (response == null
                    || (response.getStatus() == 404 && Objects.toString(response.getContentType(), "").startsWith("text/plain"))))
                response = Responses.json(404, java.util.Map.of("error", "Not found."));
            if (path.startsWith(Protocol.API) && response != null && response.getStatus() == 400
                    && Objects.toString(response.getContentType(), "").startsWith("text/plain")) {
                String message = new String(response.getBody(), StandardCharsets.UTF_8);
                if (message.equals("The request body is not valid JSON") || message.equals("Missing required request body")
                        || message.startsWith("$: expected an object"))
                    message = "Malformed JSON request.";
                response = Responses.json(400, java.util.Map.of("error", message));
            }
            if (path.startsWith(Protocol.API) && response != null
                    && Objects.toString(response.getContentType(), "").startsWith("application/json"))
                response.header("Cache-Control", "no-store");
            return response == null ? null : headers(response);
        } catch (Problem error) {
            return new Errors().problem(error);
        }
    }

    private static HttpServer.Response headers(HttpServer.Response response) {
        return response.header("X-Content-Type-Options", "nosniff")
                .header("Referrer-Policy", "same-origin")
                .header("X-Frame-Options", "DENY");
    }

    void checkOrigin(HttpServer.Request request) {
        String host = request.getHeader("Host");
        if (!Set.of("localhost:" + port, "127.0.0.1:" + port).contains(Objects.toString(host, "")))
            throw new Problem(403, "Use the localhost application address.");
        String origin = request.getHeader("Origin");
        if (origin != null && !origin.equals("http://" + host))
            throw new Problem(403, "Cross-origin access is not allowed.");
        if (!Set.of("GET", "HEAD").contains(request.getMethod())
                && !token.equals(request.getHeader(Protocol.TOKEN_HEADER)))
            throw new Problem(403, "Reload the app to obtain a valid request token.");
        boolean navigation = "GET".equals(request.getMethod()) && !request.getTarget().startsWith(Protocol.API)
                && "navigate".equals(request.getHeader("Sec-Fetch-Mode"))
                && "document".equals(request.getHeader("Sec-Fetch-Dest"));
        if ("cross-site".equals(request.getHeader("Sec-Fetch-Site")) && !navigation)
            throw new Problem(403, "Cross-site access is not allowed.");
    }
}
