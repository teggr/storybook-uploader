package io.github.teggr.storybook.web.library;

import io.github.teggr.storybook.flows.StoryFlow;
import io.github.teggr.storybook.library.internal.LibraryImports;
import io.github.teggr.storybook.library.internal.LibraryService;
import io.github.teggr.storybook.utils.jobs.Jobs;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.web.StoryPageSupport;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class LibraryPagesController {
    private final LibraryService library;
    private final LibraryImports imports;
    private final Jobs jobs;
    private final StoryPageSupport pages;

    public LibraryPagesController(LibraryService library, LibraryImports imports, Jobs jobs, StoryPageSupport pages) {
        this.library = library;
        this.imports = imports;
        this.jobs = jobs;
        this.pages = pages;
    }

    @GetMapping("/stories/library")
    String library(@RequestParam("flow") String id,
                   @RequestParam(value = "q", defaultValue = "") String query,
                   @RequestParam(value = "sort", defaultValue = "recent") String sort,
                   HttpSession session, CsrfToken csrf, Model model) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        if (query.length() > 200) throw new Problem(400, "Search terms must contain at most 200 characters.");
        return pages.show("library", flow, csrf, List.of(), null, library.list(query.trim(), sort),
                query, sort, "", model);
    }

    @GetMapping("/stories/import")
    String importPage(@RequestParam("flow") String id,
                      @RequestParam(value = "imported", defaultValue = "false") boolean imported,
                      HttpSession session, CsrfToken csrf, Model model) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        if (imported && flow.importCompleted) model.addAttribute("message", "MP3 saved to your library.");
        return pages.show("import", flow, csrf, List.of(), null, List.of(), "", "recent", "", model);
    }

    @PostMapping("/stories/import")
    String importAudio(@RequestParam("flow") String id,
                       @RequestParam(value = "file", required = false) MultipartFile file,
                       HttpSession session) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        imports.importAudio(file);
        flow.importCompleted = true;
        return StoryPageSupport.redirect("import", flow) + "&imported=true";
    }

    @PostMapping("/stories/select-audio")
    String selectAudio(@RequestParam("flow") String id, @RequestParam("audio") String audioId,
                       HttpSession session) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        library.get(audioId);
        synchronized (flow) {
            flow.previewGeneration++;
            flow.audioId = audioId;
            flow.preview = null;
        }
        return StoryPageSupport.redirect("tonies", flow);
    }

    @PostMapping("/stories/delete-audio")
    String deleteAudio(@RequestParam("flow") String id, @RequestParam("audio") String audioId,
                       HttpSession session, RedirectAttributes redirect) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        synchronized (jobs) {
            if (jobs.busy()) throw new Problem(409, "Wait for the active operation before deleting audio.");
            library.delete(audioId);
        }
        synchronized (flow) {
            if (flow.audioId.equals(audioId)) flow.audioId = "";
        }
        redirect.addFlashAttribute("message", "Saved MP3 deleted. Chapters already uploaded to Tonies were not removed.");
        return StoryPageSupport.redirect("library", flow);
    }
}
