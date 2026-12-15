package io.github.teggr.storybook.web;

import jakarta.servlet.http.HttpSession;
import java.util.function.Supplier;

public final class SessionState {
    private SessionState() {}

    // Callers must also hold the session monitor when reading or changing the returned state.
    public static <T> T get(HttpSession session, Class<T> type, Supplier<T> factory) {
        synchronized (session) {
            Object existing = session.getAttribute(type.getName());
            if (existing == null) {
                T state = factory.get();
                session.setAttribute(type.getName(), state);
                return state;
            }
            if (!type.isInstance(existing)) throw new IllegalStateException("Invalid session state: " + type.getName());
            return type.cast(existing);
        }
    }
}
