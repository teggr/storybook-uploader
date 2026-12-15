package io.github.teggr.storybook.web;

import io.github.teggr.storybook.flows.StoryFlow;
import io.github.teggr.storybook.library.Audio;
import io.github.teggr.storybook.library.internal.LibraryService;
import io.github.teggr.storybook.tonie.internal.Credentials;
import io.github.teggr.storybook.utils.jobs.Jobs;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.youtube.media.MediaTools;
import java.util.List;
import java.util.Map;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;

@Component
public class StoryPageSupport {
    private static final Map<String, String> PAGE_PATHS = Map.of(
            "library", "/library",
            "tonies", "/tonies",
            "import", "/library/import",
            "youtube", "/youtube",
            "account", "/tonies/account");

    private final LibraryService library;
    private final Credentials credentials;
    private final Jobs jobs;

    public StoryPageSupport(LibraryService library, Credentials credentials, Jobs jobs) {
        this.library = library;
        this.credentials = credentials;
        this.jobs = jobs;
    }

    public String show(String tab, StoryFlow flow, CsrfToken csrf, List<Map<String, Object>> tonies,
                       Map<String, Object> destination, List<Audio> items, String query,
                       String sort, String notice, Model model) throws Exception {
        MediaTools.Preview preview;
        String selectedId;
        synchronized (flow) {
            preview = flow.preview;
            selectedId = flow.audioId;
        }
        Audio selected = null;
        if (!selectedId.isEmpty()) {
            try {
                selected = library.get(selectedId);
            } catch (Problem error) {
                if (error.status != 404) throw error;
                synchronized (flow) {
                    if (flow.audioId.equals(selectedId)) flow.audioId = "";
                }
                notice = "The selected story is no longer in the library. Choose another story.";
            }
        }
        model.addAttribute("page", new StoryPage(tab, flow, csrf, jobs.list(), tonies, destination,
                preview, selected, items, query, sort, notice, credentials.configured(), jobs.busy()));
        return "story-page";
    }

    public static String redirect(String tab, StoryFlow flow) {
        return "redirect:" + pageUrl(tab, flow);
    }

    public static String pageUrl(String tab, StoryFlow flow) {
        String path = tab == null ? null : PAGE_PATHS.get(tab);
        if (path == null) throw new IllegalArgumentException("Invalid story page: " + tab);
        return path + "?flow=" + flow.id;
    }
}
