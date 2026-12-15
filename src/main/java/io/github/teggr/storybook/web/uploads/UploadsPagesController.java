package io.github.teggr.storybook.web.uploads;

import io.github.teggr.storybook.uploads.FileUploads;
import io.github.teggr.storybook.web.StoryPageSupport;
import java.util.List;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.SessionAttributes;
import org.springframework.web.multipart.MultipartFile;

@Controller
@SessionAttributes("uploadsSession")
public class UploadsPagesController {
    private final FileUploads uploads;
    private final StoryPageSupport pages;

    public UploadsPagesController(FileUploads uploads, StoryPageSupport pages) {
        this.uploads = uploads;
        this.pages = pages;
    }

    @ModelAttribute("uploadsSession")
    UploadsSession uploadsSession() {
        return new UploadsSession();
    }

    @GetMapping("/uploads")
    String importPage(@ModelAttribute(value = "uploadsSession", binding = false) UploadsSession uploadsSession,
                      @RequestParam(value = "imported", defaultValue = "false") boolean imported,
                      CsrfToken csrf, Model model) throws Exception {
        synchronized (uploadsSession) {
            if (imported && uploadsSession.completed)
                model.addAttribute("message", "MP3 saved to your library.");
        }
        return pages.show("import", csrf, List.of(), null, null, List.of(), "", "recent", "",
                null, null, 0, model);
    }

    @PostMapping("/uploads")
    String importAudio(@ModelAttribute(value = "uploadsSession", binding = false) UploadsSession uploadsSession,
                       @RequestParam(value = "file", required = false) MultipartFile file) throws Exception {
        uploads.importAudio(file);
        synchronized (uploadsSession) { uploadsSession.completed = true; }
        return StoryPageSupport.redirect("import") + "?imported=true";
    }
}
