package io.github.teggr.storybook.web.tonie;

import io.github.teggr.storybook.web.SessionState;
import jakarta.servlet.http.HttpSession;

public final class TonieFlow {
    public String selected = "";
    public String jobId = "";
    public String dismissedJob = "";

    public static TonieFlow get(HttpSession session) {
        return SessionState.get(session, TonieFlow.class, TonieFlow::new);
    }
}
