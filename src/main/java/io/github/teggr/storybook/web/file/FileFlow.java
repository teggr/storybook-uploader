package io.github.teggr.storybook.web.file;

import io.github.teggr.storybook.web.SessionState;
import jakarta.servlet.http.HttpSession;

final class FileFlow {
    public boolean importCompleted;

    static FileFlow get(HttpSession session) {
        return SessionState.get(session, FileFlow.class, FileFlow::new);
    }
}
