package io.github.teggr.storybook.utils.storage;

import io.github.teggr.storybook.StorybookProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.stereotype.Component;

@Component
public class FileStorage {

    private final StorybookProperties storybookProperties;

    public FileStorage(StorybookProperties storybookProperties) {
        this.storybookProperties = storybookProperties;
    }

    public Path resolve(String directory) throws IOException {
        Path relative = Path.of(directory);
        Path root = storybookProperties.dataDirectory().normalize();
        Path resolved = root.resolve(relative).normalize();
        if (relative.isAbsolute() || !resolved.startsWith(root))
            throw new IllegalArgumentException("Storage directory must be relative to the data directory: " + directory);
        return Files.createDirectories(resolved);
    }

}
