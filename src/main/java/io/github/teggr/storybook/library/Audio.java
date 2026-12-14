package io.github.teggr.storybook.library;

public record Audio(String id, String title, double duration, long bytes, String created, String source, String creator, boolean artwork) {
    public AudioView view() {
        return new AudioView(id, title, duration, bytes, created, source, creator,
                artwork ? "/api/artwork/" + id : "");
    }
}