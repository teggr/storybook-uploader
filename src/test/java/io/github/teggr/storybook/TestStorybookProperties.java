package io.github.teggr.storybook;

import java.nio.file.Path;

public final class TestStorybookProperties {
    private TestStorybookProperties() {}

    public static StorybookProperties withData(Path data) {
        StorybookProperties properties = new StorybookProperties();
        properties.setData(data.toString());
        return properties;
    }
}
