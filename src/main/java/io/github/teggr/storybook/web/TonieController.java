package io.github.teggr.storybook.web;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import io.github.teggr.storybook.tonie.Tonies;
import io.github.teggr.storybook.utils.Values;
import io.github.teggr.storybook.utils.jobs.Jobs;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.web.Requests.DeleteChapter;
import jakarta.validation.Valid;
import java.util.Map;
import java.util.Objects;

@RestController
public class TonieController {
    private final Tonies tonies;
    private final Jobs jobs;

    public TonieController(Tonies tonies, Jobs jobs) {
        this.tonies = tonies;
        this.jobs = jobs;
    }

    @GetMapping("/api/tonies")
    public ResponseEntity<Object> list() throws Exception {
        return Responses.json(200, Map.of("items", tonies.list()));
    }

    @PostMapping("/api/tonies/delete-chapter")
    public ResponseEntity<Object> deleteChapter(@Valid @RequestBody Requests.DeleteChapter request) throws Exception {
        synchronized (jobs) {
            if (jobs.busy()) throw new Problem(409, "Wait for the current job before deleting a chapter.");
            return Responses.json(200, tonies.deleteChapter(Objects.toString(request.tonie(), ""),
                    Objects.toString(request.revision(), ""), Values.integer(request.position(), "position")));
        }
    }
}
