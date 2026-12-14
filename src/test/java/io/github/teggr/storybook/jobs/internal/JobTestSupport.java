package io.github.teggr.storybook.jobs.internal;

import io.github.teggr.storybook.StorybookProperties;

import static io.github.teggr.storybook.migrate.TestJson.mapper;

import io.github.teggr.storybook.library.internal.LibraryService;
import io.github.teggr.storybook.tonie.internal.TonieService;
import io.github.teggr.storybook.youtube.AudioJobs;
import io.github.teggr.storybook.youtube.media.MediaTools;
import java.util.List;
import java.util.Map;

public final class JobTestSupport implements AutoCloseable {
    private final JobStore store;
    private final JobsService jobs;

    public JobTestSupport(LibraryService library) throws Exception {
        store = new JobStore(new StorybookProperties(library.root.toString()), mapper());
        jobs = new JobsService(store, new AudioJobs(library, new MediaTools(mapper()), new TonieService()));
    }

    public void save(Map<String, Object> job) throws Exception { store.saveJob(job); }
    public List<Map<String, Object>> list() throws Exception { return jobs.list(); }
    @Override public void close() { jobs.close(); }
}
