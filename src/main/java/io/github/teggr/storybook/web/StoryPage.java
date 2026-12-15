package io.github.teggr.storybook.web;

import io.github.teggr.storybook.flows.StoryFlow;
import io.github.teggr.storybook.library.Audio;
import io.github.teggr.storybook.youtube.media.MediaTools;
import java.util.List;
import java.util.Map;
import org.springframework.security.web.csrf.CsrfToken;

public record StoryPage(String tab, StoryFlow flow, CsrfToken csrf, List<Map<String, Object>> jobs,
                        List<Map<String, Object>> tonies, Map<String, Object> destination,
                        MediaTools.Preview preview, Audio audio, List<Audio> audioItems, String query, String sort,
                        String notice, boolean configured, boolean busy) {
    public record JobPanel(String tab, StoryFlow flow, CsrfToken csrf, List<Map<String, Object>> jobs) {}
}
