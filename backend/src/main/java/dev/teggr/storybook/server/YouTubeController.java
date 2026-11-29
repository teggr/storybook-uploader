package dev.teggr.storybook.server;

import com.codename1.backend.HttpServer;
import com.codename1.backend.annotations.GetMapping;
import com.codename1.backend.annotations.PostMapping;
import com.codename1.backend.annotations.RequestBody;
import com.codename1.backend.annotations.RequestParam;
import com.codename1.backend.annotations.RestController;
import com.codename1.backend.validation.Valid;
import dev.teggr.storybook.ApiContracts.PreviewRequest;
import dev.teggr.storybook.ApiContracts.PreviewView;

@RestController
public class YouTubeController {
    private final MediaTools media;

    public YouTubeController(MediaTools media) {
        this.media = media;
    }

    @PostMapping("/api/preview")
    public PreviewView preview(@Valid @RequestBody PreviewRequest request) throws Exception {
        return media.preview(request.url()).view();
    }

    @GetMapping("/api/thumbnail")
    public HttpServer.Response thumbnail(@RequestParam(value = "id", required = false) String id) throws Exception {
        return new HttpServer.Response(200, "image/jpeg", media.thumbnail(id))
                .header("Cache-Control", "private, max-age=3600");
    }
}
