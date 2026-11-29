package dev.teggr.storybook.server;

import com.codename1.backend.HttpServer;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.web.HandlerInterceptor;
import com.codename1.backend.web.HandlerMethod;
import com.fasterxml.jackson.core.JsonProcessingException;
import java.io.IOException;
import java.util.Objects;
import java.util.Set;

@Component
public final class RequestBodies implements HandlerInterceptor {
    private static final Set<String> JSON_ROUTES = Set.of(
            "/api/preview", "/api/credentials", "/api/tonies/delete-chapter", "/api/jobs");
    private final Jobs jobs;

    public RequestBodies(Jobs jobs) { this.jobs = jobs; }

    @Override
    public HttpServer.Response preHandle(HttpServer.Request request, HandlerMethod handler) throws IOException {
        if (!"POST".equals(handler.getHttpMethod())) return null;
        String path = handler.getPattern();
        if ("/api/credentials".equals(path) || "/api/tonies/delete-chapter".equals(path)) {
            synchronized (jobs) {
                if (jobs.busy()) throw new Problem(409, "/api/credentials".equals(path)
                        ? "Wait for the current job before changing credentials."
                        : "Wait for the current job before deleting a chapter.");
            }
        }
        if (JSON_ROUTES.contains(path)) check(request);
        if ("/api/jobs".equals(path)) {
            synchronized (jobs) {
                if (jobs.busy()) {
                    try { Json.object(request.getBody()); }
                    catch (JsonProcessingException error) { throw new Problem(400, "Malformed JSON request."); }
                    throw new Problem(409, "Another audio job is active. Wait for it to finish.");
                }
            }
        }
        return null;
    }

    private static void check(HttpServer.Request request) {
        if (request.getBodyLength() > 16_384) throw new Problem(413, "Request is too large.");
        if (!Objects.toString(request.getHeader("Content-Type"), "").startsWith("application/json"))
            throw new Problem(415, "Expected application/json.");
    }

}
