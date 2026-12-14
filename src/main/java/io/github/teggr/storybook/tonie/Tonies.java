package io.github.teggr.storybook.tonie;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import io.github.teggr.storybook.youtube.media.MediaTools;

public interface Tonies {

    List<Map<String, Object>> list() throws Exception;

    Map<String, Object> destination(String key) throws Exception;

    void checkCapacity(String key, String revision, int position, double duration) throws Exception;

    Map<String, Object> deleteChapter(String key, String revision, int index) throws Exception;

    void upload(String key, String revision, int position, String title, Path file,
            double duration, MediaTools.Progress progress) throws Exception;

}