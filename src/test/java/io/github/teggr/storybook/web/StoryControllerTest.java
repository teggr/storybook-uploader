package io.github.teggr.storybook.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.support.AbstractTestExecutionListener;
import org.springframework.test.web.servlet.MockMvc;

import io.github.teggr.storybook.library.Audio;
import io.github.teggr.storybook.library.internal.LibraryService;
import io.github.teggr.storybook.tonie.internal.Credentials;
import io.github.teggr.storybook.tonie.internal.TonieService;
import io.github.teggr.storybook.utils.jobs.Jobs;
import io.github.teggr.storybook.utils.media.Mp3Audio;
import io.github.teggr.storybook.utils.storage.FileCleanup;
import io.github.teggr.storybook.youtube.media.MediaTools;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest
@AutoConfigureMockMvc
@WithMockUser
@DirtiesContext
@TestExecutionListeners(listeners = StoryControllerTest.Cleanup.class,
        mergeMode = TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
class StoryControllerTest {
    private static final Path ROOT = temporaryRoot();
    @Autowired MockMvc mvc;
    @Autowired Credentials credentials;
    @Autowired LibraryService library;
    @Autowired Jobs jobs;
    @MockitoBean TonieService tonies;
    @MockitoBean MediaTools media;
    @MockitoBean Mp3Audio mp3Audio;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("storybook.data", ROOT::toString);
    }

    @BeforeEach
    void setup() throws Exception {
        credentials.save("fixture@example.com", "fixture-password");
        when(tonies.list()).thenReturn(List.of(character()));
        when(tonies.destination("fixture")).thenReturn(character());
        when(mp3Audio.probe(any(Path.class))).thenReturn(30.0);
    }

    @Test
    void rootRedirectsToTheLibraryAndStoriesPrefixIsRemoved() throws Exception {
        MockHttpSession session = new MockHttpSession();
        var root = mvc.perform(get("/").session(session)).andReturn().getResponse();
        assertEquals(302, root.getStatus());
        assertEquals("/library", root.getRedirectedUrl());
        assertNull(session.getAttribute("story"));
        assertEquals(404, mvc.perform(get("/stories").session(session)).andReturn().getResponse().getStatus());
    }

    @Test
    void pagesUseSessionStateAndRenderEscapedLibraryItems() throws Exception {
        MockHttpSession session = new MockHttpSession();
        var item = library.publish(Files.writeString(library.staging.resolve("fixture.mp3"), "audio"),
                "<script>story</script>", 30, "import");
        var page = mvc.perform(get("/library").session(session))
                .andReturn().getResponse();
        assertEquals(200, page.getStatus(), page.getContentAsString());
        assertTrue(page.getContentAsString().contains("&lt;script&gt;story&lt;/script&gt;"));
        assertTrue(page.getContentAsString().contains("/library/media/audio/" + item.id()));
        assertFalse(page.getContentAsString().contains("id=\"job-panel\""));
        var stream = mvc.perform(get("/library/media/audio/" + item.id()).header("Range", "bytes=1-2")
                .session(session)).andReturn();
        stream.getAsyncResult(5000);
        var range = mvc.perform(asyncDispatch(stream)).andReturn().getResponse();
        assertEquals(206, range.getStatus());
        assertEquals("bytes 1-2/5", range.getHeader("Content-Range"));
        assertEquals("ud", range.getContentAsString());
        assertEquals(206, mvc.perform(head("/library/media/audio/" + item.id()).header("Range", "bytes=1-2")
                .session(session)).andReturn().getResponse().getStatus());
        assertEquals(403, mvc.perform(post("/tonies/select-audio").param("audio", item.id())
                .session(session)).andReturn().getResponse().getStatus());
        assertEquals(302, mvc.perform(post("/tonies/select-audio").param("audio", item.id())
                .session(session).with(csrf())).andReturn().getResponse().getStatus());
        assertNotNull(session.getAttribute("tonieSession"));
        assertEquals(302, mvc.perform(post("/tonies/select-tonie").param("tonie", "fixture")
                .session(session).with(csrf())).andReturn().getResponse().getStatus());
        var review = mvc.perform(get("/tonies").session(session))
                .andReturn().getResponse();
        assertEquals(200, review.getStatus(), review.getContentAsString());
        assertTrue(review.getContentAsString().contains("Upload saved MP3"));
        assertTrue(review.getContentAsString().contains("At the end (append)"));
        String oldRevision = selectionRevision(review.getContentAsString());
        Audio other = library.publish(Files.writeString(library.staging.resolve("second.mp3"), "audio"),
                "Another story", 30, "import");
        assertEquals(302, mvc.perform(post("/tonies/select-audio").param("audio", other.id())
                .session(session).with(csrf())).andReturn().getResponse().getStatus());
        assertEquals(409, mvc.perform(post("/tonies/upload").param("tonie", "fixture")
                .param("revision", "rev-1").param("position", "0").param("source", "audio:" + item.id())
                .param("selectionRevision", oldRevision)
                .param("title", "Story").session(session).with(csrf())).andReturn().getResponse().getStatus());
        assertEquals(302, mvc.perform(post("/tonies/select-audio").param("audio", item.id())
                .session(session).with(csrf())).andReturn().getResponse().getStatus());
        assertEquals(409, mvc.perform(post("/tonies/upload").param("tonie", "fixture")
                .param("revision", "rev-1").param("position", "0").param("source", "audio:" + item.id())
                .param("selectionRevision", oldRevision)
                .param("title", "Story").session(session).with(csrf())).andReturn().getResponse().getStatus());
        String currentPage = mvc.perform(get("/tonies").session(session))
                .andReturn().getResponse().getContentAsString();
        assertEquals(302, mvc.perform(post("/tonies/upload").param("tonie", "fixture")
                .param("revision", "rev-1").param("position", "0").param("source", "audio:" + item.id())
                .param("selectionRevision", selectionRevision(currentPage))
                .param("title", "Story").session(session).with(csrf())).andReturn().getResponse().getStatus());
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while (jobs.busy() && System.nanoTime() < deadline) Thread.sleep(20);
        assertFalse(jobs.busy());
        assertEquals("COMPLETE", jobs.list().get(0).get("stage"));
        var toniePanel = mvc.perform(get("/tonies/jobs")
                .header("HX-Request", "true").session(session)).andReturn().getResponse();
        assertEquals(200, toniePanel.getStatus());
        assertTrue(toniePanel.getContentAsString().contains("Uploaded and chapter order verified."));
        assertTrue(toniePanel.getContentAsString().contains("/tonies/jobs/dismiss"));
        var youtubePanel = mvc.perform(get("/youtube/jobs")
                .header("HX-Request", "true").session(session)).andReturn().getResponse();
        assertFalse(youtubePanel.getContentAsString().contains("Uploaded and chapter order verified."));
        var dismissed = mvc.perform(post("/tonies/jobs/dismiss")
                .param("job", jobs.list().get(0).get("id").toString())
                .session(session).with(csrf())).andReturn().getResponse();
        assertEquals(302, dismissed.getStatus());
        assertEquals("/tonies", dismissed.getRedirectedUrl());
        var dismissedPanel = mvc.perform(get("/tonies/jobs")
                .session(session)).andReturn().getResponse();
        assertFalse(dismissedPanel.getContentAsString().contains("Uploaded and chapter order verified."));
        assertEquals(404, mvc.perform(get("/jobs").session(session))
                .andReturn().getResponse().getStatus());
    }

    @Test
    void invalidPageRequestReturnsHtmlError() throws Exception {
        var response = mvc.perform(get("/library").param("q", "x".repeat(201))).andReturn().getResponse();
        assertEquals(400, response.getStatus());
        assertTrue(response.getContentType().startsWith("text/html"));
        assertTrue(response.getContentAsString().contains("Search terms must contain at most 200 characters."));
    }

    @Test
    void navigationHighlightsTheCurrentViewAndTonieAccount() throws Exception {
        MockHttpSession session = new MockHttpSession();
        Map<String, String> routes = Map.of("library", "/library", "tonies", "/tonies",
                "import", "/uploads", "youtube", "/youtube", "account", "/tonies/account");
        for (var route : routes.entrySet()) {
            String tab = route.getKey();
            var response = mvc.perform(get(route.getValue()).session(session))
                    .andReturn().getResponse();
            assertEquals(200, response.getStatus(), tab);
            String page = response.getContentAsString();
            String nav = page.substring(page.indexOf("<nav>"), page.indexOf("</nav>"));
            assertTrue(nav.indexOf("href=\"/library\"") < nav.indexOf("href=\"/tonies\""), tab);
            assertTrue(nav.indexOf("href=\"/tonies\"") < nav.indexOf("href=\"/uploads\""), tab);
            String active = "account".equals(tab) ? "/tonies" : route.getValue();
            assertTrue(nav.contains("href=\"" + active + "\" class=\"active\""), tab);
            assertTrue(nav.contains("aria-current=\"" + ("account".equals(tab) ? "location" : "page") + "\""), tab);
        }
    }

    @Test
    void importsAndDeletesThroughForms() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String emptyLibrary = mvc.perform(get("/library").session(session))
                .andReturn().getResponse().getContentAsString();
        assertTrue(emptyLibrary.contains("No stories saved yet"));
        assertTrue(emptyLibrary.contains("/uploads"));
        assertTrue(emptyLibrary.contains("/youtube"));
        assertTrue(emptyLibrary.contains("Import from YouTube"));
        assertFalse(emptyLibrary.contains("id=\"import-form\""));

        String importPage = mvc.perform(get("/uploads").session(session))
                .andReturn().getResponse().getContentAsString();
        assertTrue(importPage.contains("id=\"import-form\""));
        assertTrue(importPage.contains("action=\"/uploads\""));
        assertEquals(404, mvc.perform(get("/library/import").session(session))
                .andReturn().getResponse().getStatus());
        assertEquals(404, mvc.perform(multipart("/library/import").session(session).with(csrf()))
                .andReturn().getResponse().getStatus());

        var missingFile = mvc.perform(multipart("/uploads")
                .session(session).with(csrf())).andReturn().getResponse();
        assertEquals(400, missingFile.getStatus());
        assertTrue(missingFile.getContentType().startsWith("text/html"));
        assertTrue(missingFile.getContentAsString().contains("Choose an MP3 file."));

        MockMultipartFile file = new MockMultipartFile("file", "Imported.mp3", "audio/mpeg", new byte[] {1, 2, 3});
        var importResponse = mvc.perform(multipart("/uploads").file(file)
                .session(session).with(csrf())).andReturn().getResponse();
        assertEquals(302, importResponse.getStatus());
        assertEquals("/uploads?imported=true", importResponse.getRedirectedUrl());
        assertTrue(importResponse.getRedirectedUrl().contains("imported=true"));
        String xhrCompletion = mvc.perform(get(importResponse.getRedirectedUrl())
                        .header("X-Requested-With", "XMLHttpRequest").session(session))
                .andReturn().getResponse().getContentAsString();
        assertTrue(xhrCompletion.contains("Go to library"));
        String completion = mvc.perform(get(importResponse.getRedirectedUrl()).session(session))
                .andReturn().getResponse().getContentAsString();
        assertTrue(completion.contains("Go to library"));
        assertTrue(completion.contains("Import another"));
        assertFalse(completion.contains("id=\"import-form\""));
        String anotherImport = mvc.perform(get("/uploads").session(session))
                .andReturn().getResponse().getContentAsString();
        assertTrue(anotherImport.contains("id=\"import-form\""));

        Audio imported = library.list("Imported").get(0);
        assertEquals(302, mvc.perform(post("/library/delete-audio").param("audio", imported.id())
                .session(session).with(csrf())).andReturn().getResponse().getStatus());
        assertTrue(library.list("Imported").isEmpty());
    }

    @Test
    void libraryAndYoutubeAreAvailableWithoutTonieCredentials() throws Exception {
        Files.deleteIfExists(ROOT.resolve("tonie-credentials.json"));
        MockHttpSession session = new MockHttpSession();

        assertEquals(200, mvc.perform(get("/library").session(session))
                .andReturn().getResponse().getStatus());
        assertEquals(200, mvc.perform(get("/youtube").session(session))
                .andReturn().getResponse().getStatus());
        var toniesPage = mvc.perform(get("/tonies").session(session))
                .andReturn().getResponse();
        assertEquals(302, toniesPage.getStatus());
        assertEquals("/tonies/account", toniesPage.getRedirectedUrl());
    }

    @Test
    void htmxSessionExpiryRequestsAFullLoginNavigation() throws Exception {
        var response = mvc.perform(get("/youtube/jobs").header("HX-Request", "true").with(anonymous()))
                .andReturn().getResponse();
        assertEquals(401, response.getStatus());
        assertEquals("/login", response.getHeader("HX-Redirect"));
        assertEquals(302, mvc.perform(get("/library/media/audio/example.js").with(anonymous()))
                .andReturn().getResponse().getStatus());
        assertEquals(200, mvc.perform(get("/webjars/htmx.org/2.0.10/dist/htmx.min.js").with(anonymous()))
                .andReturn().getResponse().getStatus());
        var manifest = mvc.perform(get("/assets/manifest.webmanifest").with(anonymous())).andReturn().getResponse();
        assertEquals(200, manifest.getStatus());
        assertTrue(manifest.getContentAsString().contains("\"display\": \"standalone\""));
        assertEquals(200, mvc.perform(get("/assets/apple-touch-icon.png").with(anonymous()))
                .andReturn().getResponse().getStatus());
    }

    @Test
    void youtubePreviewAndJobStateAreSessionScoped() throws Exception {
        MockHttpSession session = new MockHttpSession();
        MockHttpSession otherSession = new MockHttpSession();
        String url = "https://youtu.be/abcdefghijk";
        when(media.preview(url)).thenReturn(new MediaTools.Preview("abcdefghijk",
                "https://www.youtube.com/watch?v=abcdefghijk", "Fixture video", "Fixture creator", 30));
        when(media.preview("https://www.youtube.com/watch?v=abcdefghijk"))
                .thenReturn(new MediaTools.Preview("abcdefghijk",
                        "https://www.youtube.com/watch?v=abcdefghijk", "Fixture video", "Fixture creator", 30));
        when(media.download(any(), any(), any())).thenAnswer(invocation -> {
            Path dir = invocation.getArgument(1);
            return Files.write(dir.resolve("audio.mp3"), new byte[] {1, 2, 3});
        });
        when(media.thumbnail(anyString())).thenReturn(new byte[] {1, 2, 3});
        assertEquals(302, mvc.perform(post("/youtube/preview").param("url", url)
                .session(session).with(csrf())).andReturn().getResponse().getStatus());
        assertNotNull(session.getAttribute("youtubeSession"));
        assertNull(session.getAttribute("tonieSession"));
        String firstPage = mvc.perform(get("/youtube").session(session))
                .andReturn().getResponse().getContentAsString();
        String secondPage = mvc.perform(get("/youtube").session(session))
                .andReturn().getResponse().getContentAsString();
        assertTrue(firstPage.contains("Fixture video"));
        assertTrue(firstPage.contains("Videos are imported into your library first."));
        assertFalse(firstPage.contains("Choose a Tonie"));
        assertTrue(firstPage.contains("Save to library"));
        assertTrue(secondPage.contains("Fixture video"));
        String otherPage = mvc.perform(get("/youtube").session(otherSession))
                .andReturn().getResponse().getContentAsString();
        assertFalse(otherPage.contains("Fixture video"));
        String toniesBeforeImport = mvc.perform(get("/tonies").session(session))
                .andReturn().getResponse().getContentAsString();
        assertFalse(toniesBeforeImport.contains("Fixture video"));
        String revision = selectionRevision(firstPage);
        assertEquals(302, mvc.perform(post("/youtube/download")
                        .param("selectionRevision", revision).session(session).with(csrf()))
                .andReturn().getResponse().getStatus());
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while (jobs.busy() && System.nanoTime() < deadline) Thread.sleep(20);
        assertFalse(jobs.busy());
        assertEquals(1, library.list("Fixture video").stream()
                .filter(item -> item.title().equals("Fixture video")).count());
        String toniesAfterImport = mvc.perform(get("/tonies").session(session))
                .andReturn().getResponse().getContentAsString();
        assertTrue(toniesAfterImport.contains("Fixture video"));
        assertFalse(toniesAfterImport.contains("Upload saved MP3"));
        assertEquals(302, mvc.perform(post("/tonies/select-tonie").param("tonie", "fixture")
                .session(session).with(csrf())).andReturn().getResponse().getStatus());
        assertEquals(302, mvc.perform(post("/tonies/select-audio")
                        .param("audio", library.list("Fixture video").get(0).id())
                        .session(session).with(csrf()))
                .andReturn().getResponse().getStatus());
        String toniesAfterSelection = mvc.perform(get("/tonies").session(session))
                .andReturn().getResponse().getContentAsString();
        assertTrue(toniesAfterSelection.contains("Upload saved MP3"));
        var panel = mvc.perform(get("/youtube/jobs")
                .header("HX-Request", "true").session(session)).andReturn().getResponse();
        assertEquals(200, panel.getStatus());
        assertTrue(panel.getContentAsString().contains("Fixture video"));
        assertTrue(panel.getContentAsString().contains("Go to library"));
        assertTrue(panel.getContentAsString().contains("Next video"));
        assertFalse(panel.getContentAsString().contains("<html"));
        var next = mvc.perform(post("/youtube/next-video")
                .param("selectionRevision", revision)
                .session(session).with(csrf())).andReturn().getResponse();
        assertEquals(302, next.getStatus());
        String nextPage = mvc.perform(get("/youtube").session(session))
                .andReturn().getResponse().getContentAsString();
        assertFalse(nextPage.contains("id=\"video-selection\""));
        assertFalse(nextPage.contains("Fixture video"));
        String toniesPageAfterNext = mvc.perform(get("/tonies").session(session))
                .andReturn().getResponse().getContentAsString();
        assertTrue(toniesPageAfterNext.contains("Fixture video"));
        assertTrue(toniesPageAfterNext.contains("Upload saved MP3"));
    }

    @Test
    void failedYoutubeImportCanRetryTheSamePreview() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String url = "https://youtu.be/abcdefghijk";
        when(media.preview(url)).thenReturn(new MediaTools.Preview("abcdefghijk", url, "Retry fixture video", "", 30));
        var attempts = new java.util.concurrent.atomic.AtomicInteger();
        when(media.download(any(), any(), any())).thenAnswer(invocation -> {
            if (attempts.getAndIncrement() == 0) throw new IOException("Fixture download failed");
            Path dir = invocation.getArgument(1);
            return Files.write(dir.resolve("audio.mp3"), new byte[] {1, 2, 3});
        });
        when(media.thumbnail(anyString())).thenReturn(new byte[] {1, 2, 3});

        assertEquals(302, mvc.perform(post("/youtube/preview").param("url", url)
                .session(session).with(csrf())).andReturn().getResponse().getStatus());
        String revision = youtubeRevision(session);
        assertEquals(302, mvc.perform(post("/youtube/download")
                .param("selectionRevision", revision)
                .session(session).with(csrf())).andReturn().getResponse().getStatus());
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while (jobs.busy() && System.nanoTime() < deadline) Thread.sleep(20);
        assertFalse(jobs.busy());

        String failedPanel = mvc.perform(get("/youtube/jobs")
                .header("HX-Request", "true").session(session)).andReturn().getResponse().getContentAsString();
        assertTrue(failedPanel.contains("Retry"));
        assertTrue(failedPanel.contains("Fixture download failed"));
        assertEquals(302, mvc.perform(post("/youtube/download")
                .param("selectionRevision", revision)
                .session(session).with(csrf())).andReturn().getResponse().getStatus());
        deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while (jobs.busy() && System.nanoTime() < deadline) Thread.sleep(20);
        assertFalse(jobs.busy());
        assertEquals(2, attempts.get());
        assertEquals(1, library.list("Retry fixture video").size());
        String completedPanel = mvc.perform(get("/youtube/jobs")
                .header("HX-Request", "true").session(session)).andReturn().getResponse().getContentAsString();
        assertTrue(completedPanel.contains("Go to library"));
        assertTrue(completedPanel.contains("Next video"));
    }

    @Test
    void slowYoutubePreviewDoesNotReplaceTonieSessionSelection() throws Exception {
        MockHttpSession session = new MockHttpSession();
        Audio item = library.publish(Files.writeString(library.staging.resolve("race.mp3"), "audio"),
                "Race selection", 30, "import");
        assertEquals(302, mvc.perform(post("/tonies/select-audio").param("audio", item.id())
                .session(session).with(csrf())).andReturn().getResponse().getStatus());
        var started = new java.util.concurrent.CountDownLatch(1);
        var finish = new java.util.concurrent.CountDownLatch(1);
        String url = "https://youtu.be/abcdefghijk";
        when(media.preview(url)).thenAnswer(invocation -> {
            started.countDown();
            if (!finish.await(10, java.util.concurrent.TimeUnit.SECONDS)) throw new IOException("Fixture timed out");
            return new MediaTools.Preview("abcdefghijk", url, "Old preview", "", 30);
        });
        var worker = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var preview = worker.submit(() -> mvc.perform(post("/youtube/preview")
                    .param("url", url).session(session).with(user("fixture")).with(csrf()))
                    .andReturn().getResponse());
            assertTrue(started.await(10, java.util.concurrent.TimeUnit.SECONDS));
            Audio other = library.publish(Files.writeString(library.staging.resolve("race-newer.mp3"), "audio"),
                    "Newer library selection", 30, "import");
            assertEquals(302, mvc.perform(post("/tonies/select-audio")
                    .param("audio", other.id()).session(session).with(csrf())).andReturn().getResponse().getStatus());
            finish.countDown();
            assertEquals(302, preview.get(10, java.util.concurrent.TimeUnit.SECONDS).getStatus());
            assertEquals(302, mvc.perform(post("/tonies/select-tonie").param("tonie", "fixture")
                    .session(session).with(csrf())).andReturn().getResponse().getStatus());
            String page = mvc.perform(get("/tonies").session(session))
                    .andReturn().getResponse().getContentAsString();
            assertTrue(page.contains("Newer library selection"));
            assertTrue(page.contains("Race selection"));
            assertTrue(page.contains("data-draft-source=\"audio:" + other.id() + "\""));
            String youtubePage = mvc.perform(get("/youtube").session(session))
                    .andReturn().getResponse().getContentAsString();
            assertTrue(youtubePage.contains("Old preview"));
        } finally {
            finish.countDown();
            worker.shutdownNow();
        }
    }

    @Test
    void changingTheLinkClearsTheSelectedPreview() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String url = "https://youtu.be/abcdefghijk";
        when(media.preview(url)).thenReturn(new MediaTools.Preview("abcdefghijk", url, "Old video", "", 30));
        assertEquals(302, mvc.perform(post("/youtube/preview").param("url", url)
                .session(session).with(csrf())).andReturn().getResponse().getStatus());
        String revision = youtubeRevision(session);
        assertEquals(403, mvc.perform(post("/youtube/clear-preview").session(session))
                .andReturn().getResponse().getStatus());
        assertEquals(204, mvc.perform(post("/youtube/clear-preview")
                        .param("selectionRevision", revision).session(session).with(csrf()))
                .andReturn().getResponse().getStatus());
        String page = mvc.perform(get("/youtube").session(session))
                .andReturn().getResponse().getContentAsString();
        assertFalse(page.contains("Old video"));
        assertEquals(400, mvc.perform(post("/youtube/download")
                        .param("selectionRevision", youtubeRevision(session)).session(session).with(csrf()))
                .andReturn().getResponse().getStatus());
    }

    @Test
    void staleYoutubeActionsCannotClearOrDownloadANewerSelection() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String first = "https://youtu.be/abcdefghijk";
        String second = "https://youtu.be/lmnopqrstuv";
        when(media.preview(first)).thenReturn(new MediaTools.Preview("abcdefghijk", first, "First video", "", 30));
        when(media.preview(second)).thenReturn(new MediaTools.Preview("lmnopqrstuv", second, "Second video", "", 30));
        assertEquals(302, mvc.perform(post("/youtube/preview").param("url", first)
                .session(session).with(csrf())).andReturn().getResponse().getStatus());
        String oldRevision = youtubeRevision(session);
        assertEquals(302, mvc.perform(post("/youtube/preview").param("url", second)
                .session(session).with(csrf())).andReturn().getResponse().getStatus());
        for (String action : List.of("clear-preview", "download", "next-video")) {
            assertEquals(409, mvc.perform(post("/youtube/" + action)
                    .param("selectionRevision", oldRevision).session(session).with(csrf()))
                    .andReturn().getResponse().getStatus(), action);
        }
        String page = mvc.perform(get("/youtube").session(session))
                .andReturn().getResponse().getContentAsString();
        assertTrue(page.contains("Second video"));
    }

    private String youtubeRevision(MockHttpSession session) throws Exception {
        return selectionRevision(mvc.perform(get("/youtube").session(session))
                .andReturn().getResponse().getContentAsString());
    }

    private static String selectionRevision(String page) {
        var matcher = java.util.regex.Pattern.compile("name=\"selectionRevision\" value=\"(\\d+)\"").matcher(page);
        assertTrue(matcher.find(), "Missing selection revision");
        return matcher.group(1);
    }

    private static Map<String, Object> character() {
        return Map.of("key", "fixture", "name", "Bunny", "revision", "rev-1", "remaining", 5400,
                "used", 30, "slots", 98, "chapters", List.of(Map.of("title", "A story", "duration", 30)));
    }

    private static Path temporaryRoot() {
        try {
            return Files.createTempDirectory("storybook-mvc-test-");
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    static class Cleanup extends AbstractTestExecutionListener {
        @Override public int getOrder() { return 1000; }
        @Override public void afterTestClass(TestContext context) throws Exception {
            FileCleanup.clean(ROOT);
        }
    }
}
