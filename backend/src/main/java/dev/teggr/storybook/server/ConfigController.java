package dev.teggr.storybook.server;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import jakarta.validation.Valid;
import dev.teggr.storybook.ApiContracts.AppConfig;
import java.util.Map;

@RestController
public class ConfigController {
    private final Credentials credentials;
    private final Jobs jobs;
    private final LocalSecurity security;

    public ConfigController(Credentials credentials, Jobs jobs, LocalSecurity security) {
        this.credentials = credentials;
        this.jobs = jobs;
        this.security = security;
    }

    @GetMapping("/api/config")
    public AppConfig config() {
        return new AppConfig(security.token(), MediaTools.MAX_BYTES, credentials.configured());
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
