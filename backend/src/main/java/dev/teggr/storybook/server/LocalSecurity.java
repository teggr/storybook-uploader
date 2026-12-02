package dev.teggr.storybook.server;

import dev.teggr.storybook.Protocol;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class LocalSecurity extends OncePerRequestFilter {
    private final String token = UUID.randomUUID().toString();
    private final AppSettings settings;
    private final boolean webAvailable;

    public LocalSecurity(AppSettings settings) {
        this.settings = settings;
        webAvailable = settings.web == null ? new ClassPathResource("static/index.html").exists()
                : Files.isRegularFile(settings.web.resolve("index.html"));
    }

    String token() { return token; }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("Referrer-Policy", "same-origin");
        response.setHeader("X-Frame-Options", "DENY");
        try {
            checkOrigin(request);
            if (request.getRequestURI().startsWith(Protocol.API)) response.setHeader("Cache-Control", "no-store");
            else if (!request.getRequestURI().equals("/actuator/health")) {
                if (!Set.of("GET", "HEAD").contains(request.getMethod()))
                    throw new Problem(405, "Method not allowed.");
                if (!webAvailable) {
                    response.setStatus(503);
                    response.setContentType("text/plain;charset=UTF-8");
                    if (!"HEAD".equals(request.getMethod()))
                        response.getWriter().write("Build the browser and package with -Pdistribution, or set STORYBOOK_WEB_ROOT, then restart the backend.");
                    return;
                }
            }
            chain.doFilter(request, response);
        } catch (Problem error) {
            writeProblem(response, error);
        }
    }

    static void writeProblem(HttpServletResponse response, Problem error) throws IOException {
        response.setStatus(error.status);
        response.setContentType("application/json;charset=UTF-8");
        response.setHeader("Cache-Control", "no-store");
        response.getWriter().write(Json.write(java.util.Map.of("error", error.getMessage())));
    }

    void checkOrigin(HttpServletRequest request) {
        int port = settings.port == 0 ? request.getLocalPort() : settings.port;
        String host = request.getHeader("Host");
        String normalized = Objects.toString(host, "").toLowerCase(Locale.ROOT);
        if (!Set.of("localhost:" + port, "127.0.0.1:" + port).contains(normalized)
                && !settings.allowedHosts.contains(normalized))
            throw new Problem(403, "Use the localhost application address.");
        String origin = request.getHeader("Origin");
        boolean localHost = Set.of("localhost:" + port, "127.0.0.1:" + port).contains(normalized);
        boolean localOrigin = localHost && origin != null && origin.equals("http://" + host);
        boolean configuredOrigin = settings.appOrigin != null && origin != null
                && origin.equals(settings.appOrigin)
                && normalized.equals(java.net.URI.create(settings.appOrigin).getRawAuthority().toLowerCase(Locale.ROOT));
        if (origin != null && !localOrigin && !configuredOrigin)
            throw new Problem(403, "Cross-origin access is not allowed.");
        boolean navigation = "GET".equals(request.getMethod()) && !request.getRequestURI().startsWith(Protocol.API)
                && "navigate".equals(request.getHeader("Sec-Fetch-Mode"))
                && "document".equals(request.getHeader("Sec-Fetch-Dest"));
        if ("cross-site".equals(request.getHeader("Sec-Fetch-Site")) && !navigation)
            throw new Problem(403, "Cross-site access is not allowed.");
    }

    void checkToken(HttpServletRequest request) {
        if (!Set.of("GET", "HEAD").contains(request.getMethod())
                && !token.equals(request.getHeader(Protocol.TOKEN_HEADER)))
            throw new Problem(403, "Reload the app to obtain a valid request token.");
    }
}
