package dev.teggr.storybook.server;

import java.net.URI;
import java.nio.file.Path;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

final class FixtureServer implements AutoCloseable {
    private final Map<String, Object> properties;
    private final MediaTools media;
    private final TonieService tonies;
    private final int port;
    private ConfigurableApplicationContext context;
    private MockMvc mvc;

    FixtureServer(Path data, Path web, int port, MediaTools media, TonieService tonies) {
        this.port = port;
        this.media = media;
        this.tonies = tonies;
        var fixtureProperties = new java.util.HashMap<String, Object>(TestAuth.PROPERTIES);
        fixtureProperties.putAll(Map.of("storybook.data", data.toAbsolutePath().toString(),
                "storybook.web-root", web.toAbsolutePath().toString(), "server.port", port,
                "server.address", "127.0.0.1", "spring.main.banner-mode", "off"));
        properties = Map.copyOf(fixtureProperties);
        var mock = new AnnotationConfigWebApplicationContext();
        mock.setServletContext(new MockServletContext());
        mock.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fixture", properties));
        supply(mock);
        mock.register(FixtureConfiguration.class);
        try {
            mock.refresh();
            context = mock;
            tonies.setCredentials(context.getBean(Credentials.class));
            mvc = MockMvcBuilders.webAppContextSetup(mock).apply(springSecurity()).build();
        } catch (RuntimeException error) {
            mock.close();
            throw error;
        }
    }

    private void supply(ConfigurableApplicationContext app) {
        app.addBeanFactoryPostProcessor(factory -> {
            factory.registerSingleton("media", media);
            factory.registerSingleton("tonies", tonies);
        });
    }

    void start() {
        context.close();
        var app = new SpringApplication(FixtureConfiguration.class);
        app.setDefaultProperties(properties);
        app.addInitializers(this::supply);
        context = app.run();
        tonies.setCredentials(context.getBean(Credentials.class));
    }

    Response handle(Request request) throws Exception {
        var builder = MockMvcRequestBuilders.request(request.method, URI.create(request.target)).content(request.body);
        builder.header("Authorization", "Bearer " + TestAuth.token());
        request.headers.forEach(builder::header);
        builder.with(incoming -> { incoming.setLocalPort(port); return incoming; });
        var result = mvc.perform(builder).andReturn();
        if (result.getRequest().isAsyncStarted()) {
            result.getAsyncResult(5000);
            result = mvc.perform(MockMvcRequestBuilders.asyncDispatch(result)).andReturn();
        }
        return new Response(result.getResponse());
    }

    public void close() { context.close(); }

    record Request(String method, String target, Map<String, String> headers, byte[] body) {
        static Request of(String method, String target, Map<String, String> headers, byte[] body) {
            return new Request(method, target, headers, body);
        }
    }

    record Response(MockHttpServletResponse response) {
        int getStatus() { return response.getStatus(); }
        byte[] getBody() { return response.getContentAsByteArray(); }
        String getHeader(String name) { return response.getHeader(name); }
    }

    @TestConfiguration
    @EnableAutoConfiguration(exclude = UserDetailsServiceAutoConfiguration.class)
    @Import({Services.class, AppSettings.class, AuthSettings.class, AuthController.class, BrowserFixtureAuth.class, TestAuth.Configuration.class, LocalSecurity.class, RequestBodies.class,
            SecurityConfiguration.class, WebConfiguration.class, Errors.class,
            ConfigController.class, YouTubeController.class, TonieController.class,
            JobsController.class, LibraryController.class, WebController.class})
    static class FixtureConfiguration {}
}
