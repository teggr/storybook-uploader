package io.github.teggr.storybook.web;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import io.github.teggr.storybook.jobs.internal.JobsService;
import io.github.teggr.storybook.migrate.ApiContracts;
import io.github.teggr.storybook.migrate.ApiContracts.JobRequest;

import java.util.Map;

@RestController
public class JobsController {
    private final JobsService jobs;

    public JobsController(JobsService jobs) {
        this.jobs = jobs;
    }

    @GetMapping("/api/jobs")
    public ResponseEntity<String> list() throws Exception {
        return Responses.json(200, Map.of("items", jobs.list()));
    }

    @PostMapping("/api/jobs")
    public ResponseEntity<String> start(@RequestBody JobRequest request) throws Exception {
        return Responses.json(202, jobs.start(request));
    }
}
