package io.github.teggr.storybook.web.youtube;

import jakarta.validation.constraints.NotBlank;

record Preview(
@NotBlank(message = "Enter a YouTube video link (watch, shorts or youtu.be), not a playlist.") String url) {}