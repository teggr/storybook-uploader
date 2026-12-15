package io.github.teggr.storybook.library;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

public interface Library {

    List<Audio> list(String search) throws IOException;

    List<Audio> list(String search, String sort) throws IOException;

    Audio get(String id) throws IOException;

    Path file(String id);

    Audio publish(Path mp3, String title, double duration, String source) throws Exception;

    Audio publish(Path mp3, String title, double duration, String source, String creator) throws Exception;

    void saveArtwork(String id, byte[] bytes) throws IOException;

    byte[] artwork(String id) throws IOException;

    void delete(String id) throws Exception;

}