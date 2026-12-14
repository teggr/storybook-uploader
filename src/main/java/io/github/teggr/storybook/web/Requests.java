package io.github.teggr.storybook.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

final class Requests {
    private Requests() {}

    record Preview(
            @NotBlank(message = "Enter a YouTube video link (watch, shorts or youtu.be), not a playlist.") String url) {}

    record Credentials(
            @NotBlank(message = "Enter a valid Tonie account username and password.") String username,
            @NotBlank(message = "Enter a valid Tonie account username and password.")
            @Size(max = 1024, message = "Enter a valid Tonie account username and password.") String password) {}

    record DeleteChapter(String tonie, String revision,
            @NotNull(message = "position must be a whole number.") Object position) {}
}
