package io.github.teggr.storybook.jobs;

import java.util.Map;

public interface JobRecovery {
    String interruptionMessage(Map<String, Object> job);
}
