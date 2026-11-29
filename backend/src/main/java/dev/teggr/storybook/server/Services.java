package dev.teggr.storybook.server;

import com.codename1.backend.Config;
import com.codename1.backend.annotations.Bean;
import com.codename1.backend.annotations.Configuration;
import java.nio.file.Path;

@Configuration
public class Services {
    @Bean(destroyMethod = "close")
    public Library library(Config config) throws Exception {
        String directory = config.get("storybook.data", "data");
        return new Library(Path.of(directory.isBlank() ? "data" : directory));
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
}
