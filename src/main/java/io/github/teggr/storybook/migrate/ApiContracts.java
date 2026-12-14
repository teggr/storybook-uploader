package io.github.teggr.storybook.migrate;

import java.util.List;

/** JSON contracts shared by the client and backend. */
public final class ApiContracts {
    private ApiContracts() {}

    public record AppConfig(String token, long maxImportBytes, boolean credentialsConfigured) {}

    public record PreviewRequest(String url) {}

    public record CredentialsRequest(
            String username, String password) {}

    public record DeleteChapterRequest(String tonie, String revision, Integer position) {}

    // Library mode ignores position even when it is not numeric.
    public record JobRequest(String url, String audioId, String mode, String title,
                             String tonie, String revision, Object position) {}

    public record PreviewView(String id, String url, String title, String creator, double duration, String thumbnail) {}

    public record AudioView(String id, String title, double duration, long bytes, String created, String source,
                            String creator, String artwork) {}

    public record AudioList(List<AudioView> items) {}
}
