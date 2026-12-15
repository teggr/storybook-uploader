package io.github.teggr.storybook.utils.media;

import io.github.teggr.storybook.utils.Values;
import io.github.teggr.storybook.utils.process.ProcessRunner;
import io.github.teggr.storybook.utils.problems.Problem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

@Service
public class Mp3Audio {
    public static final long MAX_BYTES = 250L * 1024 * 1024;
    private final String ffprobe;
    private final ObjectMapper mapper;

    public Mp3Audio(ObjectMapper mapper) {
        this.mapper = mapper;
        ffprobe = Values.env("FFPROBE", "ffprobe");
    }

    public double probe(Path file) throws Exception {
        if (!Files.isRegularFile(file) || Files.size(file) == 0 || Files.size(file) > MAX_BYTES)
            throw new Problem(400, "Audio must be a non-empty MP3 no larger than 250 MiB.");
        var info = mapper.readTree(ProcessRunner.run(List.of(ffprobe, "-v", "error", "-show_entries",
                "format=duration,format_name:stream=codec_name,codec_type", "-of", "json", file.toString()),
                Duration.ofSeconds(30), line -> {}));
        if (!"mp3".equals(info.path("format").path("format_name").asText()))
            throw new Problem(400, "The selected file is not an MP3 file.");
        boolean audio = false;
        for (var stream : info.path("streams")) {
            if ("audio".equals(stream.path("codec_type").asText())) {
                if (!"mp3".equals(stream.path("codec_name").asText()))
                    throw new Problem(400, "The selected file is not MP3 audio.");
                audio = true;
            }
        }
        double duration = info.path("format").path("duration").asDouble();
        if (!audio || !Double.isFinite(duration) || duration <= 0)
            throw new Problem(400, "Could not determine a valid MP3 duration.");
        return duration;
    }
}
