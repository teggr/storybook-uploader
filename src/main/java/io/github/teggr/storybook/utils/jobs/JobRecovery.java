package io.github.teggr.storybook.utils.jobs;

import java.util.Map;

public interface JobRecovery {
    String interruptionMessage(Map<String, Object> job);
}
