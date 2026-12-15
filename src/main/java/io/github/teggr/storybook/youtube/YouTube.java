package io.github.teggr.storybook.youtube;

import java.io.IOException;
import java.nio.file.Path;

public interface YouTube {

    String videoId(String input);

    Preview preview(String url) throws Exception;

    byte[] thumbnail(String id) throws IOException, InterruptedException;

    Path download(Preview preview, Path staging, Progress progress) throws Exception;

}
