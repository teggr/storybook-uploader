package io.github.teggr.storybook.web;

import io.github.teggr.storybook.library.Audio;
import java.util.List;
import java.util.Map;
import j2html.tags.DomContent;
import org.springframework.security.web.csrf.CsrfToken;

public record StoryPage(String tab, String flowId, CsrfToken csrf, DomContent jobsPanel,
                        List<Map<String, Object>> tonies, Map<String, Object> destination,
                        StorySelection.Video preview, Audio audio, long selectionRevision,
                        List<Audio> audioItems, String query, String sort,
                        String notice, boolean configured, boolean busy) {
}
