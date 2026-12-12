package dev.teggr.storybook.server;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.server.servlet.ConfigurableServletWebServerFactory;
import jakarta.servlet.MultipartConfigElement;

@Configuration
public class Services {
    @Bean(destroyMethod = "close")
    public Library library(AppSettings settings) throws Exception {
        return new Library(settings.data);
    }

    @Bean
    public Credentials credentials(Library library) {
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

    @Bean(destroyMethod = "close")
    public Jobs jobs(Library library, MediaTools media, TonieService tonies) {
        return new Jobs(library, media, tonies);
    }

    @Bean
    public LibraryImports libraryImports(Library library, MediaTools media, Jobs jobs) {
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
