package io.github.teggr.storybook.utils.jobs;

/** Wire names shared by the Java client and JVM backend. */
public final class Protocol {
    public static final String API = "/api/";
    public static final String TOKEN_HEADER = "X-CSRF-TOKEN";
    public static final String COMPLETE = "COMPLETE";
    public static final String FAILED = "FAILED";
    public static final String INTERRUPTED = "INTERRUPTED";

    private Protocol() {}

    public static boolean terminal(String stage) {
        return COMPLETE.equals(stage) || FAILED.equals(stage) || INTERRUPTED.equals(stage);
    }
}
