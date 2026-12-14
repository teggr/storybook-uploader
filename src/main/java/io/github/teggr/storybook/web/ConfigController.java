package io.github.teggr.storybook.web;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.web.csrf.CsrfToken;
import jakarta.validation.Valid;
import io.github.teggr.storybook.jobs.internal.JobsService;
import io.github.teggr.storybook.migrate.Credentials;
import io.github.teggr.storybook.migrate.Problem;
import io.github.teggr.storybook.migrate.ApiContracts.AppConfig;
import io.github.teggr.storybook.youtube.media.MediaTools;

import java.util.Map;

@RestController
public class ConfigController {
    private final Credentials credentials;
    private final JobsService jobs;
    public ConfigController(Credentials credentials, JobsService jobs) {
        this.credentials = credentials;
        this.jobs = jobs;
    }

    @GetMapping("/api/config")
    public AppConfig config(CsrfToken csrf) {
        return new AppConfig(csrf.getToken(), MediaTools.MAX_BYTES, credentials.configured());
    }

    @PostMapping("/api/credentials")
    public ResponseEntity<String> saveCredentials(@Valid @RequestBody Requests.Credentials request) throws Exception {
        synchronized (jobs) {
            if (jobs.busy()) throw new Problem(409, "Wait for the current job before changing credentials.");
            credentials.save(request.username(), request.password());
        }
        return Responses.json(200, Map.of("configured", true));
    }
}
