package dev.teggr.storybook.server;

import com.codename1.backend.HttpServer;
import com.codename1.backend.annotations.GetMapping;
import com.codename1.backend.annotations.PostMapping;
import com.codename1.backend.annotations.RequestBody;
import com.codename1.backend.annotations.RestController;
import com.codename1.backend.validation.Valid;
import dev.teggr.storybook.ApiContracts.DeleteChapterRequest;
import java.util.Map;
import java.util.Objects;

@RestController
public class TonieController {
    private final TonieService tonies;
    private final Jobs jobs;

    public TonieController(TonieService tonies, Jobs jobs) {
        this.tonies = tonies;
        this.jobs = jobs;
    }

    @GetMapping("/api/tonies")
    public HttpServer.Response list() throws Exception {
        return Responses.json(200, Map.of("items", tonies.list()));
    }

    @PostMapping("/api/tonies/delete-chapter")
    public HttpServer.Response deleteChapter(@Valid @RequestBody DeleteChapterRequest request) throws Exception {
        synchronized (jobs) {
            if (jobs.busy()) throw new Problem(409, "Wait for the current job before deleting a chapter.");
            return Responses.json(200, tonies.deleteChapter(Objects.toString(request.tonie(), ""),
                    Objects.toString(request.revision(), ""), request.position()));
        }
    }
}
