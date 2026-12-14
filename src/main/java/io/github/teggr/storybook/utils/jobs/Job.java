package io.github.teggr.storybook.utils.jobs;

import java.util.Map;

public interface Job {
    void validate() throws Exception;

    Map<String, Object> metadata();

    void execute(Context context) throws Exception;

    String failureMessage(Exception failure, String stage);

    default void cancel() {}

    interface Context {
        void update(String stage, int percent);
        void put(String key, Object value) throws Exception;
    }
}
