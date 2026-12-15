package io.github.teggr.storybook.migrate;

import java.net.URI;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;

import io.github.teggr.storybook.tonie.internal.Credentials;
import io.github.teggr.storybook.tonie.internal.TonieService;
import io.github.teggr.storybook.StorybookProperties;
import io.github.teggr.storybook.AudioJobRecovery;
import io.github.teggr.storybook.web.Errors;
import io.github.teggr.storybook.web.StoryPageExceptionHandler;
import io.github.teggr.storybook.web.StoryPageComponent;
import io.github.teggr.storybook.web.StoryPageSupport;
import io.github.teggr.storybook.web.HomeController;
import io.github.teggr.storybook.web.config.WebConfiguration;
import io.github.teggr.storybook.web.uploads.UploadsPagesController;
import io.github.teggr.storybook.web.library.LibraryController;
import io.github.teggr.storybook.web.library.LibraryPagesController;
import io.github.teggr.storybook.web.tonie.TonieJobsComponent;
import io.github.teggr.storybook.web.tonie.ToniePagesController;
import io.github.teggr.storybook.web.youtube.YouTubeJobsComponent;
import io.github.teggr.storybook.web.youtube.YouTubePagesController;
import io.github.teggr.storybook.web.security.LoginComponent;
import io.github.teggr.storybook.web.security.LoginController;
import io.github.teggr.storybook.web.security.LogoutComponent;
import io.github.teggr.storybook.web.security.SecurityConfiguration;
import io.github.teggr.storybook.web.youtube.YouTubeController;
import io.github.teggr.storybook.youtube.media.MediaTools;
import io.github.teggr.storybook.utils.media.Mp3Audio;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

final class FixtureServer implements AutoCloseable {
    private final Map<String, Object> properties;
    private final MediaTools media;
    private final Mp3Audio mp3Audio;
    private final TonieService tonies;
    private final int port;
    private ConfigurableApplicationContext context;
    private MockMvc mvc;

    FixtureServer(Path data, Path web, int port, MediaTools media, TonieService tonies) {
        this(data, web, port, media, tonies, Map.of());
    }

    FixtureServer(Path data, Path web, int port, MediaTools media, TonieService tonies, Map<String, Object> overrides) {
        this(data, web, port, media, new Mp3Audio(TestJson.mapper()), tonies, overrides);
    }

    FixtureServer(Path data, Path web, int port, MediaTools media, Mp3Audio mp3Audio, TonieService tonies) {
        this(data, web, port, media, mp3Audio, tonies, Map.of());
    }

    private FixtureServer(Path data, Path web, int port, MediaTools media, Mp3Audio mp3Audio,
                          TonieService tonies, Map<String, Object> overrides) {
        this.port = port;
        this.media = media;
        this.mp3Audio = mp3Audio;
        this.tonies = tonies;
        properties = new HashMap<>(Map.of("storybook.data", data.toAbsolutePath().toString(),
                "server.port", port,
                "server.address", "127.0.0.1", "spring.main.banner-mode", "off",
                "spring.servlet.multipart.max-file-size", "250MB",
                "spring.servlet.multipart.max-request-size", "251MB",
                "j2html.base-packages", "io.github.teggr.storybook"));
        properties.putAll(overrides);
        var mock = new AnnotationConfigWebApplicationContext();
        mock.setServletContext(new MockServletContext());
        mock.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fixture", properties));
        supply(mock);
        mock.register(FixtureConfiguration.class);
        try {
            mock.refresh();
            context = mock;
            tonies.setCredentials(context.getBean(Credentials.class));
            mvc = MockMvcBuilders.webAppContextSetup(mock)
                    .defaultRequest(MockMvcRequestBuilders.get("/").with(user("articulate")))
                    .apply(springSecurity()).build();
        } catch (RuntimeException error) {
            mock.close();
            throw error;
        }
    }

    private void supply(ConfigurableApplicationContext app) {
        app.addBeanFactoryPostProcessor(factory -> {
            factory.registerSingleton("media", media);
            factory.registerSingleton("mp3Audio", mp3Audio);
            factory.registerSingleton("tonies", tonies);
        });
    }

    void start() {
        context.close();
        var app = new SpringApplication(FixtureConfiguration.class);
        app.addInitializers(appContext -> appContext.getEnvironment().getPropertySources()
                .addFirst(new MapPropertySource("fixture", properties)));
        app.addInitializers(this::supply);
        context = app.run();
        tonies.setCredentials(context.getBean(Credentials.class));
    }

    Response handle(Request request) throws Exception {
        var builder = MockMvcRequestBuilders.request(request.method, URI.create(request.target)).content(request.body);
        request.headers.forEach((name, value) -> {
            if (!"X-CSRF-TOKEN".equalsIgnoreCase(name)) builder.header(name, value);
        });
        if (request.headers.containsKey("X-CSRF-TOKEN")) builder.with(csrf().asHeader());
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
    @EnableAutoConfiguration
    @EnableConfigurationProperties(StorybookProperties.class)
    @ComponentScan(basePackages = {"io.github.teggr.storybook.utils.jobs",
            "io.github.teggr.storybook.utils.storage", "io.github.teggr.storybook.library",
            "io.github.teggr.storybook.tonie", "io.github.teggr.storybook.youtube",
            "io.github.teggr.storybook.uploads"},
            excludeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE,
                    classes = {MediaTools.class, TonieService.class}))
    @Import({AudioJobRecovery.class, SecurityConfiguration.class, WebConfiguration.class, Errors.class,
            LoginController.class, LoginComponent.class, LogoutComponent.class,
            StoryPageComponent.class, TonieJobsComponent.class, YouTubeJobsComponent.class,
            StoryPageSupport.class, StoryPageExceptionHandler.class, LibraryPagesController.class, UploadsPagesController.class,
            ToniePagesController.class, YouTubePagesController.class,
            YouTubeController.class,
            LibraryController.class, HomeController.class})
    static class FixtureConfiguration {}
}
