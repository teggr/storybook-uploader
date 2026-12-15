package io.github.teggr.storybook.web.file;

import io.github.teggr.storybook.library.internal.LibraryImports;
import io.github.teggr.storybook.web.StoryPageSupport;
import io.github.teggr.storybook.web.StorySession;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

@Controller
public class FilePagesController {
    private final LibraryImports imports;
    private final StoryPageSupport pages;

    public FilePagesController(LibraryImports imports, StoryPageSupport pages) {
        this.imports = imports;
        this.pages = pages;
    }

    @GetMapping("/library/import")
    String importPage(@RequestParam("flow") String id,
                      @RequestParam(value = "imported", defaultValue = "false") boolean imported,
                      HttpSession session, CsrfToken csrf, Model model) throws Exception {
        StorySession.require(session, id);
        synchronized (session) {
            if (imported && FileFlow.get(session).importCompleted)
                model.addAttribute("message", "MP3 saved to your library.");
        }
        return pages.show("import", id, session, csrf, List.of(), null, null, List.of(), "", "recent", "", model);
    }

    @PostMapping("/library/import")
    String importAudio(@RequestParam("flow") String id,
                       @RequestParam(value = "file", required = false) MultipartFile file,
                       HttpSession session) throws Exception {
        StorySession.require(session, id);
        imports.importAudio(file);
        synchronized (session) { FileFlow.get(session).importCompleted = true; }
        return StoryPageSupport.redirect("import", id) + "&imported=true";
    }
}
