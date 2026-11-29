package dev.teggr.storybook.server;

import com.codename1.backend.HttpServer;
import com.codename1.backend.annotations.GetMapping;
import com.codename1.backend.annotations.PostMapping;
import com.codename1.backend.annotations.RequestBody;
import com.codename1.backend.annotations.RestController;
import com.codename1.backend.validation.Valid;
import dev.teggr.storybook.ApiContracts.AppConfig;
import dev.teggr.storybook.ApiContracts.CredentialsRequest;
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
    public HttpServer.Response saveCredentials(@Valid @RequestBody CredentialsRequest request) throws Exception {
        synchronized (jobs) {
            if (jobs.busy()) throw new Problem(409, "Wait for the current job before changing credentials.");
            credentials.save(request.username(), request.password());
        }
        return Responses.json(200, Map.of("configured", true));
    }
}
