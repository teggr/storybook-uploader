package io.github.teggr.storybook.web;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import jakarta.validation.Valid;
import io.github.teggr.storybook.migrate.ApiContracts.PreviewView;
import io.github.teggr.storybook.web.Requests.Preview;
import io.github.teggr.storybook.youtube.media.MediaTools;

@RestController
public class YouTubeController {
    private final MediaTools media;

    public YouTubeController(MediaTools media) {
        this.media = media;
    }

    @PostMapping("/api/preview")
    public PreviewView preview(@Valid @RequestBody Requests.Preview request) throws Exception {
        return media.preview(request.url()).view();
    }

    @GetMapping({"/api/thumbnail", "/stories/media/thumbnail"})
    public ResponseEntity<byte[]> thumbnail(@RequestParam(value = "id", required = false) String id) throws Exception {
        return ResponseEntity.ok().header("Content-Type", "image/jpeg")
                .header("Cache-Control", "private, max-age=3600").body(media.thumbnail(id));
    }
}
