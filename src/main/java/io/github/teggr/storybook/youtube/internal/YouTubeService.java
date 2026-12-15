package io.github.teggr.storybook.youtube.internal;

import io.github.teggr.storybook.youtube.Preview;
import io.github.teggr.storybook.youtube.Progress;
import io.github.teggr.storybook.youtube.YouTube;
import io.github.teggr.storybook.youtube.internal.media.MediaTools;

import java.io.IOException;
import java.nio.file.Path;
import org.springframework.stereotype.Service;

@Service
public class YouTubeService implements YouTube {
    private final MediaTools media;

    public YouTubeService(MediaTools media) {
        this.media = media;
    }

    @Override
    public String videoId(String input) {
        return MediaTools.videoId(input);
    }

    @Override
    public Preview preview(String url) throws Exception {
        return media.preview(url);
    }

    @Override
    public byte[] thumbnail(String id) throws IOException, InterruptedException {
        return media.thumbnail(id);
    }

    @Override
    public Path download(Preview preview, Path staging, Progress progress) throws Exception {
        return media.download(preview, staging, progress::update);
    }
}
