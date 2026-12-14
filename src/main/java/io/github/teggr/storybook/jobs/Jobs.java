package io.github.teggr.storybook.jobs;

import java.util.List;
import java.util.Map;

import io.github.teggr.storybook.migrate.ApiContracts.JobRequest;

public interface Jobs {

    boolean busy();

    Map<String, Object> start(JobRequest request) throws Exception;

    void update(String stage, int percent);

    List<Map<String, Object>> list() throws Exception;

}