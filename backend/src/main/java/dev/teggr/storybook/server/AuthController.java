package dev.teggr.storybook.server;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
final class AuthController {
    private final AuthSettings settings;

    AuthController(AuthSettings settings) { this.settings = settings; }

    @GetMapping("/api/auth/config")
    ResponseEntity<String> config() {
        return Responses.json(200, Map.of("domain", settings.domain, "clientId", settings.clientId,
                "audience", settings.audience));
    }
}
