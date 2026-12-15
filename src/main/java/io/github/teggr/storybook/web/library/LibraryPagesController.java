package io.github.teggr.storybook.web.library;

import io.github.teggr.storybook.library.internal.LibraryService;
import io.github.teggr.storybook.utils.jobs.Jobs;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.web.StoryPageSupport;
import java.util.List;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class LibraryPagesController {
    private final LibraryService library;
    private final Jobs jobs;
    private final StoryPageSupport pages;
    public LibraryPagesController(LibraryService library, Jobs jobs, StoryPageSupport pages) {
        this.library = library;
        this.jobs = jobs;
        this.pages = pages;
    }

    @GetMapping("/library")
    String library(@RequestParam(value = "q", defaultValue = "") String query,
                   @RequestParam(value = "sort", defaultValue = "recent") String sort,
                   CsrfToken csrf, Model model) throws Exception {
        if (query.length() > 200) throw new Problem(400, "Search terms must contain at most 200 characters.");
        return pages.show("library", csrf, List.of(), null, null, library.list(query.trim(), sort),
                query, sort, "", null, null, 0, model);
    }

    @PostMapping("/library/delete-audio")
    String deleteAudio(@RequestParam("audio") String audioId,
                       RedirectAttributes redirect) throws Exception {
        synchronized (jobs) {
            if (jobs.busy()) throw new Problem(409, "Wait for the active operation before deleting audio.");
            library.delete(audioId);
        }
        redirect.addFlashAttribute("message", "Saved MP3 deleted. Chapters already uploaded to Tonies were not removed.");
        return StoryPageSupport.redirect("library");
    }
}
