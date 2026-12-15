package io.github.teggr.storybook.web;

import jakarta.servlet.http.HttpSession;

public final class StorySelection {
    public record Video(String id, String url, String title, String creator, double duration) {}

    public String audioId = "";
    public Video video;
    public long revision;

    public static StorySelection get(HttpSession session) {
        return SessionState.get(session, StorySelection.class, StorySelection::new);
    }
}
