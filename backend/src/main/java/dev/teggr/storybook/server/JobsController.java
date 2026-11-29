package dev.teggr.storybook.server;

import com.codename1.backend.HttpServer;
import com.codename1.backend.annotations.GetMapping;
import com.codename1.backend.annotations.PostMapping;
import com.codename1.backend.annotations.RequestBody;
import com.codename1.backend.annotations.RestController;
import dev.teggr.storybook.ApiContracts.JobRequest;
import java.util.Map;

@RestController
public class JobsController {
    private final Jobs jobs;

    public JobsController(Jobs jobs) {
        this.jobs = jobs;
    }

    @GetMapping("/api/jobs")
    public HttpServer.Response list() throws Exception {
        return Responses.json(200, Map.of("items", jobs.list()));
    }

    @PostMapping("/api/jobs")
    public HttpServer.Response start(@RequestBody JobRequest request) throws Exception {
        return Responses.json(202, jobs.start(request));
    }
}
