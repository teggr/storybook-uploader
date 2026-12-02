package dev.teggr.storybook.server;

import com.fasterxml.jackson.core.JsonProcessingException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public final class RequestBodies extends OncePerRequestFilter {
    private static final Set<String> JSON_ROUTES = Set.of(
            "/api/preview", "/api/credentials", "/api/tonies/delete-chapter", "/api/jobs");
    private final Jobs jobs;
    private final LocalSecurity security;

    public RequestBodies(Jobs jobs, LocalSecurity security) { this.jobs = jobs; this.security = security; }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        try {
            security.checkToken(request);
            String path = request.getRequestURI();
            if ("POST".equals(request.getMethod()) && JSON_ROUTES.contains(path)) {
                if ("/api/credentials".equals(path) || "/api/tonies/delete-chapter".equals(path)) {
                    synchronized (jobs) {
                        if (jobs.busy()) throw new Problem(409, "/api/credentials".equals(path)
                                ? "Wait for the current job before changing credentials."
                                : "Wait for the current job before deleting a chapter.");
                    }
                }
                if (request.getContentLengthLong() > 16_384) throw new Problem(413, "Request is too large.");
                if (!Objects.toString(request.getContentType(), "").startsWith("application/json"))
                    throw new Problem(415, "Expected application/json.");
                byte[] bytes = request.getInputStream().readNBytes(16_385);
                if (bytes.length > 16_384) throw new Problem(413, "Request is too large.");
                request = new BufferedRequest(request, bytes);
                if ("/api/jobs".equals(path)) {
                    synchronized (jobs) {
                        if (jobs.busy()) {
                            try {
                                if (Json.object(new String(bytes, StandardCharsets.UTF_8)) == null)
                                    throw new Problem(400, "Malformed JSON request.");
                            } catch (JsonProcessingException error) { throw new Problem(400, "Malformed JSON request."); }
                            throw new Problem(409, "Another audio job is active. Wait for it to finish.");
                        }
                    }
                }
            }
            chain.doFilter(request, response);
        } catch (Problem error) {
            LocalSecurity.writeProblem(response, error);
        }
    }

    private static final class BufferedRequest extends HttpServletRequestWrapper {
        private final byte[] body;
        BufferedRequest(HttpServletRequest request, byte[] body) { super(request); this.body = body; }
        @Override public int getContentLength() { return body.length; }
        @Override public long getContentLengthLong() { return body.length; }
        @Override public ServletInputStream getInputStream() {
            var input = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override public int read() { return input.read(); }
                @Override public int read(byte[] bytes, int offset, int length) { return input.read(bytes, offset, length); }
                @Override public boolean isFinished() { return input.available() == 0; }
                @Override public boolean isReady() { return true; }
                @Override public void setReadListener(ReadListener listener) { throw new UnsupportedOperationException("Synchronous JSON input only."); }
            };
        }
        @Override public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }
}
