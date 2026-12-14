package io.github.teggr.storybook;

import java.nio.file.Path;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "storybook")
public record StorybookProperties(@DefaultValue(".data") String data) {
    public StorybookProperties {
        Objects.requireNonNull(data, "data");
    }

    public Path dataDirectory() {
        return Path.of(data).toAbsolutePath();
    }
}
