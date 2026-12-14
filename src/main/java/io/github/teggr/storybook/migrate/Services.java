package io.github.teggr.storybook.migrate;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.github.teggr.storybook.jobs.internal.JobsService;
import io.github.teggr.storybook.library.internal.LibraryService;
import io.github.teggr.storybook.tonie.internal.TonieService;
import io.github.teggr.storybook.library.internal.LibraryImports;
import io.github.teggr.storybook.youtube.media.MediaTools;

import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.server.servlet.ConfigurableServletWebServerFactory;
import jakarta.servlet.MultipartConfigElement;

@Configuration
public class Services {

    @Bean
    public Credentials credentials(LibraryService library) {
        return new Credentials(library.root);
    }

    @Bean
    public MediaTools media() {
        return new MediaTools();
    }

    @Bean
    public TonieService tonies(Credentials credentials) {
        return new TonieService(credentials);
    }

    @Bean
    public LibraryImports libraryImports(LibraryService library, MediaTools media, JobsService jobs) {
        return new LibraryImports(library, media, jobs);
    }

    @Bean
    public WebServerFactoryCustomizer<ConfigurableServletWebServerFactory> server(AppSettings settings) {
        return factory -> factory.setPort(settings.port);
    }

    @Bean
    public MultipartConfigElement multipart(AppSettings settings) {
        return new MultipartConfigElement("", settings.maxFileBytes, settings.maxRequestBytes, 0);
    }
}
