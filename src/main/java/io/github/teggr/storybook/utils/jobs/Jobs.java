package io.github.teggr.storybook.utils.jobs;

import java.util.List;
import java.util.Map;

public interface Jobs {

    boolean busy();

    Map<String, Object> start(Job job) throws Exception;

    List<Map<String, Object>> list() throws Exception;

}