package dev.teggr.storybook.server;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class WebController {
    private final Resource index;

    public WebController(AppSettings settings) {
        index = settings.web == null ? new ClassPathResource("static/index.html")
                : new FileSystemResource(settings.web.resolve("index.html"));
    }

    @GetMapping("/")
    public ResponseEntity<Resource> index() {
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).header("Cache-Control", "no-cache").body(index);
    }
}
