package io.github.teggr.storybook.utils.jobs;

// Library mode ignores position even when it is not numeric.
public record JobRequest(String url, String audioId, String mode, String title,
                         String tonie, String revision, Object position) {}