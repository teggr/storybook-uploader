package io.github.teggr.storybook;

import java.nio.file.Path;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "storybook")
public class StorybookProperties {

    private String data;

    public String getData() {
        return data;
    }

    public void setData(String data) {
        this.data = Objects.requireNonNull(data, "data");
    }

    public Path dataDirectory() {
        return Path.of(data).toAbsolutePath();
    }

}
