package io.github.teggr.storybook.migrate;

import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.nio.file.*;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.teggr.storybook.migrate.Problem;
import io.github.teggr.storybook.youtube.media.MediaTools;

class MediaToolsTest {
    @TempDir Path temp;

    @ParameterizedTest @ValueSource(strings = {
        "https://youtu.be/abcdefghijk?t=42", "https://www.youtube.com/watch?v=abcdefghijk&list=anything",
        "https://m.youtube.com/shorts/abcdefghijk", "https://youtube.com/live/abcdefghijk"
    })
    void canonicalizesVideoLinks(String link) { assertEquals("abcdefghijk", MediaTools.videoId(link)); }

    @ParameterizedTest @ValueSource(strings = {
        "https://youtube.com.evil.example/watch?v=abcdefghijk", "https://user@youtube.com/watch?v=abcdefghijk",
        "https://youtube.com:8080/watch?v=abcdefghijk", "file:///etc/passwd", "--exec bad",
        "https://youtube.com/playlist?list=abc", "https://youtu.be/../../etc", "https://youtu.be/abcdefghijk/extra"
    })
    void rejectsNonVideoInputs(String link) { assertEquals(400, assertThrows(Problem.class, () -> MediaTools.videoId(link)).status); }

    @Test void validatesArtworkContentsAndDimensions() throws Exception {
        var bytes = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB), "jpeg", bytes));
        MediaTools.validateThumbnail(bytes.toByteArray());
        assertThrows(IOException.class, () -> MediaTools.validateThumbnail(new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xd9}));
        byte[] truncated = java.util.Arrays.copyOf(bytes.toByteArray(), bytes.size() - 2);
        assertThrows(IOException.class, () -> MediaTools.validateThumbnail(truncated));
        bytes.reset();
        assertTrue(ImageIO.write(new BufferedImage(4097, 1, BufferedImage.TYPE_INT_RGB), "jpeg", bytes));
        assertThrows(IOException.class, () -> MediaTools.validateThumbnail(bytes.toByteArray()));
    }

    @Test void executableFailureIsActionable() {
        var e = assertThrows(IOException.class, () -> MediaTools.run(List.of("missing-storybook-tool-123"), Duration.ofSeconds(1), line -> {}));
        assertTrue(e.getMessage().contains("Install it"));
    }

    @Test void nonzeroToolExitIsNotSuccess() {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        assertThrows(IOException.class, () -> MediaTools.run(List.of(java, "--invalid-storybook-option"), Duration.ofSeconds(10), line -> {}));
    }

    @Test void shutdownTerminatesMediaProcessDescendants() throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        CountDownLatch started = new CountDownLatch(1);
        AtomicReference<ProcessHandle> child = new AtomicReference<>();
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            Future<?> result = worker.submit(() -> {
                try {
                    MediaTools.run(List.of(java, "-cp", classpath, ProcessFixture.class.getName(), "parent"),
                            Duration.ofSeconds(30), line -> {
                                if (line.startsWith("child=")) {
                                    child.set(ProcessHandle.of(Long.parseLong(line.substring(6))).orElseThrow());
                                    started.countDown();
                                }
                            });
                } catch (Exception error) { throw new CompletionException(error); }
            });
            assertTrue(started.await(10, TimeUnit.SECONDS), "Child process did not start");
            MediaTools.stopAll();
            assertThrows(ExecutionException.class, () -> result.get(10, TimeUnit.SECONDS));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (child.get().isAlive() && System.nanoTime() < deadline) Thread.sleep(10);
            assertFalse(child.get().isAlive(), "Media child process survived shutdown");
        } finally {
            MediaTools.stopAll();
            ProcessHandle process = child.get();
            if (process != null && process.isAlive()) process.destroyForcibly();
            worker.shutdownNow();
        }
    }

    public static final class ProcessFixture {
        public static void main(String[] args) throws Exception {
            if ("parent".equals(args[0])) {
                String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
                Process child = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"),
                        ProcessFixture.class.getName(), "child").inheritIO().start();
                System.out.println("child=" + child.pid());
                System.out.flush();
            }
            new CountDownLatch(1).await();
        }
    }

    @Test void verifiesRealMp3AndRejectsRenamedNonAudio() throws Exception {
        Path mp3 = temp.resolve("sample.mp3");
        MediaTools.run(List.of(MediaTools.env("FFMPEG", "ffmpeg"), "-nostdin", "-v", "error", "-f", "lavfi",
                "-i", "sine=frequency=440:duration=1", "-codec:a", "libmp3lame", mp3.toString()), Duration.ofSeconds(20), line -> {});
        assertTrue(new MediaTools().probe(mp3) >= 1);
        Path wav = temp.resolve("renamed.mp3");
        MediaTools.run(List.of(MediaTools.env("FFMPEG", "ffmpeg"), "-nostdin", "-v", "error", "-i",
                mp3.toString(), "-codec:a", "copy", "-f", "wav", wav.toString()), Duration.ofSeconds(20), line -> {});
        assertEquals(400, assertThrows(Problem.class, () -> new MediaTools().probe(wav)).status);
        Files.writeString(temp.resolve("invalid.mp3"), "not an audio file");
        assertThrows(IOException.class, () -> new MediaTools().probe(temp.resolve("invalid.mp3")));
    }
}
