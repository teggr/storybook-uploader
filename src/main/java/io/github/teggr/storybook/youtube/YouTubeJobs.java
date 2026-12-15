package io.github.teggr.storybook.youtube;

import io.github.teggr.storybook.utils.jobs.Job;
import io.github.teggr.storybook.utils.jobs.JobRequest;

public interface YouTubeJobs {
    
    Job create(JobRequest request);

}
