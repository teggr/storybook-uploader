package dev.teggr.storybook.server;

import com.codename1.backend.HttpServer;
import com.codename1.backend.StaticFiles;
import com.codename1.backend.web.ControllerHooks;
import com.codename1.backend.web.ExceptionResolver;
import com.codename1.backend.web.HandlerInterceptor;
import dev.teggr.storybook.Protocol;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

final class FixtureServer implements AutoCloseable, HttpServer.Handler {
    private final Library library;
    private final Jobs jobs;
    private final LocalSecurity security;
    private final HttpServer.Handler[] routes;
    private final HttpServer.Handler assets;
    private final Errors errors = new Errors();
    private final int port;
    private HttpServer server;

    FixtureServer(Path data, Path web, int port, MediaTools media, TonieService tonies) throws Exception {
        this.port = port;
        library = new Library(data);
        Credentials credentials = new Credentials(library.root);
        tonies.setCredentials(credentials);
        jobs = new Jobs(library, media, tonies);
        security = new LocalSecurity(port, web);
        var hooks = new ControllerHooks(new HandlerInterceptor[] {new RequestBodies(jobs)}, new ExceptionResolver[0]);
        routes = new HttpServer.Handler[] {
                new ConfigControllerRouter(new ConfigController(credentials, jobs, security), hooks),
                new YouTubeControllerRouter(new YouTubeController(media), hooks),
                new TonieControllerRouter(new TonieController(tonies, jobs), hooks),
                new JobsControllerRouter(new JobsController(jobs), hooks),
                new LibraryControllerRouter(new LibraryController(library, media, jobs))
        };
        assets = Files.isRegularFile(web.resolve("index.html"))
                ? new StaticFiles(web.toAbsolutePath().toString(), "/", "index.html", "no-cache")
                : request -> HttpServer.Response.text(503, "Build the web application with cn1:backend-webapp, then restart the backend.");
    }

    void start() throws IOException {
        server = HttpServer.start("127.0.0.1", port, 64, 8, this);
    }

    @Override
    public HttpServer.Response handle(HttpServer.Request request) {
        try {
            return security.doFilter(request, incoming -> {
                for (HttpServer.Handler route : routes) {
                    HttpServer.Response response = route.handle(incoming);
                    if (response != null) return response;
                }
                if (incoming.getTarget().startsWith(Protocol.API)) throw new Problem(404, "Not found.");
                return assets.handle(incoming);
            });
        } catch (Exception error) {
            return errors.response(error);
        }
    }

    @Override
    public void close() throws Exception {
        if (server != null) server.stop();
        jobs.close();
        library.close();
    }
}
