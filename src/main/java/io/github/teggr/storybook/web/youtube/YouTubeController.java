package io.github.teggr.storybook.web.youtube;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import jakarta.validation.Valid;
import io.github.teggr.storybook.youtube.Preview;
import io.github.teggr.storybook.youtube.YouTube;

@RestController
public class YouTubeController {
    private final YouTube media;

    public YouTubeController(YouTube media) {
        this.media = media;
    }

    @PostMapping("/api/preview")
    public PreviewView preview(@Valid @RequestBody Preview request) throws Exception {
        Preview preview = media.preview(request.url());
        return new PreviewView(preview.id(), preview.url(), preview.title(), preview.creator(),
                preview.duration(), "/api/thumbnail?id=" + preview.id());
    }

    @GetMapping({"/api/thumbnail", "/youtube/media/thumbnail"})
    public ResponseEntity<byte[]> thumbnail(@RequestParam(value = "id", required = false) String id) throws Exception {
        return ResponseEntity.ok().header("Content-Type", "image/jpeg")
                .header("Cache-Control", "private, max-age=3600").body(media.thumbnail(id));
    }
}
