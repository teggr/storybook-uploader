package io.github.teggr.storybook.web.youtube;

import io.github.teggr.storybook.web.SessionState;
import jakarta.servlet.http.HttpSession;

public final class YouTubeFlow {
    public String jobId = "";

    public static YouTubeFlow get(HttpSession session) {
        return SessionState.get(session, YouTubeFlow.class, YouTubeFlow::new);
    }
}
