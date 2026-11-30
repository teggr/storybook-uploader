package dev.teggr.storybook.server;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import dev.teggr.storybook.ApiContracts.JobRequest;
import java.util.Map;

@RestController
public class JobsController {
    private final Jobs jobs;

    public JobsController(Jobs jobs) {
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
