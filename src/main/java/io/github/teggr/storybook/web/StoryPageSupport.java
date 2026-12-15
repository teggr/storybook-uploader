package io.github.teggr.storybook.web;

import io.github.teggr.storybook.library.Audio;
import io.github.teggr.storybook.tonies.ToniesAccounts;
import io.github.teggr.storybook.utils.jobs.Jobs;
import java.util.List;
import java.util.Map;
import j2html.tags.DomContent;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;

@Component
public class StoryPageSupport {
    private static final Map<String, String> PAGE_PATHS = Map.of(
            "library", "/library",
            "tonies", "/tonies",
            "import", "/uploads",
            "youtube", "/youtube",
            "account", "/tonies/account");

    private final ToniesAccounts credentials;
    private final Jobs jobs;

    public StoryPageSupport(ToniesAccounts credentials, Jobs jobs) {
        this.credentials = credentials;
        this.jobs = jobs;
    }

    public String show(String tab, CsrfToken csrf, List<Map<String, Object>> tonies,
                       Map<String, Object> destination, DomContent jobsPanel, List<Audio> items, String query,
                       String sort, String notice, VideoPreview preview, Audio selected, long revision,
                       Model model) {
        model.addAttribute("page", new StoryPage(tab, csrf, jobsPanel, tonies, destination,
                preview, selected, revision, items, query, sort, notice,
                credentials.configured(), jobs.busy()));
        return "story-page";
    }

    public static String redirect(String tab) {
        return "redirect:" + pageUrl(tab);
    }

    public static String pageUrl(String tab) {
        String path = tab == null ? null : PAGE_PATHS.get(tab);
        if (path == null) throw new IllegalArgumentException("Invalid story page: " + tab);
        return path;
    }
}
