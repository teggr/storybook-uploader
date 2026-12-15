package io.github.teggr.storybook.web;

import io.github.teggr.storybook.utils.problems.Problem;
import jakarta.servlet.http.HttpSession;
import java.util.UUID;

public final class StorySession {
    private final String id = UUID.randomUUID().toString();

    private StorySession() {}

    public static String create(HttpSession session) {
        return SessionState.get(session, StorySession.class, StorySession::new).id;
    }

    public static void require(HttpSession session, String id) {
        synchronized (session) {
            Object existing = session.getAttribute(StorySession.class.getName());
            if (existing == null)
                throw new Problem(410, "This page has expired. Start a new story.");
            if (!(existing instanceof StorySession story)) throw new IllegalStateException("Invalid story session state.");
            if (!story.id.equals(id)) throw new Problem(410, "This page has expired. Start a new story.");
        }
    }
}
