package io.github.teggr.storybook.migrate;

import static io.github.teggr.storybook.migrate.TestJson.mapper;

import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.function.BiConsumer;

import io.github.teggr.storybook.tonie.Tonies;
import io.github.teggr.storybook.utils.Values;
import io.github.teggr.storybook.tonie.internal.Credentials;
import io.github.teggr.storybook.tonie.internal.TonieService;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.utils.process.ProcessRunner;
import io.github.teggr.storybook.youtube.media.MediaTools;

/** Explicit, test-only browser harness. Never logs in or mutates a real Tonie. */
public final class BrowserFixture {
    public static void main(String[] args) throws Exception {
        Path module = Path.of(System.getProperty("storybook.fixture.module", "."));
        Path data = module.resolve("target/browser-fixture");
        Files.createDirectories(data);
        Path sample = data.resolve("sample.mp3");
        if (!Files.exists(sample))
            ProcessRunner.run(List.of(Values.env("FFMPEG", "ffmpeg"), "-nostdin", "-v", "error", "-f", "lavfi",
                    "-i", "sine=frequency=440:duration=2", "-codec:a", "libmp3lame", sample.toString()),
                    Duration.ofSeconds(20), line -> {});
        MediaTools media = new MediaTools(mapper()) {
            @Override public Preview preview(String url) {
                String id = videoId(url);
                return new Preview(id, "https://www.youtube.com/watch?v=" + id,
                        "TEST: A little bedtime story", "Test fixture - no YouTube request", 2);
            }
            @Override public byte[] thumbnail(String id) throws java.io.IOException {
                var image = new java.awt.image.BufferedImage(320, 180, java.awt.image.BufferedImage.TYPE_INT_RGB);
                var graphics = image.createGraphics();
                graphics.setColor(new java.awt.Color(220, 214, 245)); graphics.fillRect(0, 0, 320, 180);
                graphics.setColor(new java.awt.Color(255, 244, 215)); graphics.fillOval(125, 45, 70, 70);
                graphics.setColor(new java.awt.Color(105, 122, 176)); graphics.fillOval(-30, 120, 380, 140);
                graphics.dispose();
                var out = new java.io.ByteArrayOutputStream();
                javax.imageio.ImageIO.write(image, "jpeg", out);
                return out.toByteArray();
            }
            @Override public Path download(Preview p, Path dir, BiConsumer<String, Integer> progress) throws Exception {
                progress.accept("DOWNLOADING", 25); Thread.sleep(1500);
                progress.accept("DOWNLOADING", 75); Thread.sleep(1500);
                progress.accept("CONVERTING", -1); Thread.sleep(1500);
                return Files.copy(sample, dir.resolve("audio.mp3"));
            }
        };
        TonieService tonies = new TonieService() {
            class Character {
                final String key, name;
                final List<Map<String, Object>> chapters = new ArrayList<>();
                int version;
                Character(String key, String name, List<Map<String, Object>> initial) {
                    this.key = key; this.name = name; chapters.addAll(initial);
                }
                Map<String, Object> view() {
                    int used = chapters.size() * 30;
                    return Map.of("key", key, "name", name, "image", "", "remaining", 5400 - used,
                            "used", used, "slots", 99 - chapters.size(), "chapters", new ArrayList<>(chapters),
                            "revision", "test-" + version);
                }
            }
            private Credentials fixtureCredentials;
            private final List<Character> characters = List.of(
                    new Character("test-bunny", "TEST: Bunny",
                            List.of(Map.of("title", "TEST: First chapter", "duration", 30, "transcoding", false))),
                    new Character("test-fox", "TEST: The adventurous little fox",
                            List.of(Map.of("title", "TEST: A very long story title for a rainy afternoon adventure",
                                    "duration", 30, "transcoding", true))),
                    new Character("test-bear", "TEST: Bear", List.of()));
            @Override public void setCredentials(Credentials credentials) { fixtureCredentials = credentials; }
            private Character character(String key) {
                return characters.stream().filter(c -> c.key.equals(key)).findFirst()
                        .orElseThrow(() -> new Problem(404, "Test character not found."));
            }
            @Override public synchronized List<Map<String, Object>> list() throws Exception {
                if ("TEST failure".equals(fixtureCredentials.get().username()))
                    throw new java.io.IOException("TEST connection failure; retry or change the account.");
                return characters.stream().map(Character::view).toList();
            }
            @Override public  synchronized Map<String, Object> destination(String key) { return character(key).view(); }
            @Override public  synchronized void upload(String key, String revision, int position, String title, Path file,
                                               double duration, Tonies.Progress progress) throws Exception {
                Character target = character(key);
                if (!revision.equals(target.view().get("revision"))) throw new Problem(409, "Test chapters changed. Refresh.");
                progress.update("UPLOADING", -1); Thread.sleep(2000);
                progress.update("COMMITTING", -1); Thread.sleep(1500);
                target.chapters.add(position, Map.of("title", title, "duration", duration, "transcoding", false));
                target.version++;
                progress.update("VERIFYING", -1); Thread.sleep(1000);
            }
            @Override public  synchronized Map<String, Object> deleteChapter(String key, String revision, int index) {
                Character target = character(key);
                if (!revision.equals(target.view().get("revision"))) throw new Problem(409, "Test chapters changed. Refresh.");
                if (index < 0 || index >= target.chapters.size()) throw new Problem(400, "Invalid test chapter.");
                target.chapters.remove(index); target.version++;
                return target.view();
            }
        };
        int port = Integer.getInteger("storybook.fixture.port", 18080);
        FixtureServer app = new FixtureServer(data.resolve("library"), module.resolve("target/classes/static"), port, media, tonies);
        app.start();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try { app.close(); } catch (Exception e) { e.printStackTrace(); }
        }));
        System.out.println("TEST FIXTURE ONLY at http://localhost:" + port + "/ - all Tonie uploads are simulated.");
        Thread.currentThread().join();
    }
}
