package io.github.teggr.storybook.web.library;

import io.github.teggr.storybook.web.SessionState;
import jakarta.servlet.http.HttpSession;

public final class LibraryFlow {
    public boolean importCompleted;

    public static LibraryFlow get(HttpSession session) {
        return SessionState.get(session, LibraryFlow.class, LibraryFlow::new);
    }
}
