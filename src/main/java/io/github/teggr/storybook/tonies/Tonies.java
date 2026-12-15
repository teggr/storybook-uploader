package io.github.teggr.storybook.tonies;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public interface Tonies {

    interface Progress {
        void update(String stage, int percent);
    }

    List<Map<String, Object>> list() throws Exception;

    Map<String, Object> destination(String key) throws Exception;

    void checkCapacity(String key, String revision, int position, double duration) throws Exception;

    Map<String, Object> deleteChapter(String key, String revision, int index) throws Exception;

    void upload(String key, String revision, int position, String title, Path file,
            double duration, Progress progress) throws Exception;

}