package dev.teggr.storybook;

import com.codename1.backend.validation.NotBlank;
import com.codename1.backend.validation.NotNull;
import com.codename1.backend.validation.Size;
import java.util.List;

/** JSON contracts shared by the client and backend. */
public final class ApiContracts {
    private ApiContracts() {}

    public record AppConfig(String token, long maxImportBytes, boolean credentialsConfigured) {}

    public record PreviewRequest(
            @NotBlank(message = "Enter a YouTube video link (watch, shorts or youtu.be), not a playlist.") String url) {}

    public record CredentialsRequest(
            @NotBlank(message = "Enter a valid Tonie account username and password.") String username,
            @NotBlank(message = "Enter a valid Tonie account username and password.")
            @Size(max = 1024, message = "Enter a valid Tonie account username and password.") String password) {}

    public record DeleteChapterRequest(String tonie, String revision,
            @NotNull(message = "position must be a whole number.") Integer position) {}

    // Library mode ignores position even when it is not numeric.
    public record JobRequest(String url, String audioId, String mode, String title,
                             String tonie, String revision, Object position) {}

    public record PreviewView(String id, String url, String title, String creator, double duration, String thumbnail) {}

    public record AudioView(String id, String title, double duration, long bytes, String created, String source,
                            String creator, String artwork) {}

    public record AudioList(List<AudioView> items) {}
}
