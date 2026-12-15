package io.github.teggr.storybook.uploads.internal;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import io.github.teggr.storybook.StorybookProperties;
import io.github.teggr.storybook.library.Library;
import io.github.teggr.storybook.uploads.FileUploads;
import io.github.teggr.storybook.utils.jobs.Jobs;
import io.github.teggr.storybook.utils.media.Mp3Audio;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.utils.storage.FileCleanup;

@Service
public final class FileUploadsService implements FileUploads {
    private final Library library;
    private final Path stagingRoot;
    private final Mp3Audio audio;
    private final Jobs jobs;

   public  FileUploadsService(Library library, StorybookProperties properties, Mp3Audio audio, Jobs jobs) {
        this.library = library;
        this.stagingRoot = properties.dataDirectory().resolve("uploads");
        this.audio = audio;
        this.jobs = jobs;
    }

   /** (non-Javadoc)
 * @see io.github.teggr.storybook.uploads.FileUploads#importAudio(org.springframework.web.multipart.MultipartFile)
 */
@Override
public  io.github.teggr.storybook.library.Audio importAudio(MultipartFile part) throws Exception {
        synchronized (jobs) {
            if (jobs.busy()) throw new Problem(409, "Wait for the current job before importing audio.");
            if (part == null || part.getOriginalFilename() == null) throw new Problem(400, "Choose an MP3 file.");
            if (part.getSize() > Mp3Audio.MAX_BYTES) throw new Problem(413, "MP3 files must be at most 250 MiB.");
            String title = part.getOriginalFilename().replace('\\', '/');
            title = title.substring(title.lastIndexOf('/') + 1).replaceFirst("(?i)\\.mp3$", "").trim();
            if (title.isBlank() || title.length() > 200) throw new Problem(400, "The file name must contain 1-200 characters.");
            Files.createDirectories(stagingRoot);
            Path dir = Files.createTempDirectory(stagingRoot, "import-");
            try {
                Path mp3 = spool(part, dir);
                return library.publish(mp3, title, audio.probe(mp3), "import");
            } finally {
                FileCleanup.clean(dir);
            }
        }
    }

  public   static Path spool(MultipartFile part, Path dir) throws IOException {
        Path mp3 = dir.resolve("audio.mp3");
        try (var in = part.getInputStream(); var out = Files.newOutputStream(mp3)) {
            byte[] buffer = new byte[65536];
            long size = 0;
            int n;
            while ((n = in.read(buffer)) != -1) {
                size += n;
                if (size > Mp3Audio.MAX_BYTES) throw new Problem(413, "MP3 files must be at most 250 MiB.");
                out.write(buffer, 0, n);
            }
        }
        return mp3;
    }
}
