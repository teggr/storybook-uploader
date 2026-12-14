package io.github.teggr.storybook.web;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import io.github.teggr.storybook.utils.jobs.JobRequest;
import io.github.teggr.storybook.utils.jobs.Jobs;
import io.github.teggr.storybook.youtube.AudioJobs;

import java.util.Map;

@RestController
public class JobsController {
    private final Jobs jobs;
    private final AudioJobs audioJobs;

    public JobsController(Jobs jobs, AudioJobs audioJobs) {
        this.jobs = jobs;
        this.audioJobs = audioJobs;
    }

    @GetMapping("/api/jobs")
    public ResponseEntity<Object> list() throws Exception {
        return Responses.json(200, Map.of("items", jobs.list()));
    }

    @PostMapping("/api/jobs")
    public ResponseEntity<Object> start(@RequestBody JobRequest request) throws Exception {
        return Responses.json(202, jobs.start(audioJobs.create(request)));
    }
}
