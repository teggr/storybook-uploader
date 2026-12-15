package io.github.teggr.storybook.web;

import io.github.teggr.storybook.flows.StoryFlow;
import io.github.teggr.storybook.library.Audio;
import io.github.teggr.storybook.library.internal.FileStore;
import io.github.teggr.storybook.library.internal.LibraryService;
import io.github.teggr.storybook.library.internal.LibraryImports;
import io.github.teggr.storybook.tonie.Tonies;
import io.github.teggr.storybook.tonie.internal.Credentials;
import io.github.teggr.storybook.utils.jobs.JobRequest;
import io.github.teggr.storybook.utils.jobs.Jobs;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.youtube.AudioJobs;
import io.github.teggr.storybook.youtube.media.MediaTools;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import jakarta.servlet.http.HttpServletResponse;

import static j2html.TagCreator.*;

@Controller
public class StoryController {
    private static final Logger LOG = LoggerFactory.getLogger(StoryController.class);
    private final Credentials credentials;
    private final Tonies tonies;
    private final LibraryService library;
    private final LibraryImports imports;
    private final MediaTools media;
    private final Jobs jobs;
    private final AudioJobs audioJobs;

    public StoryController(Credentials credentials, Tonies tonies, LibraryService library,
                    LibraryImports imports, MediaTools media, Jobs jobs, AudioJobs audioJobs) {
        this.credentials = credentials;
        this.tonies = tonies;
        this.library = library;
        this.imports = imports;
        this.media = media;
        this.jobs = jobs;
        this.audioJobs = audioJobs;
    }

    public record JobPanel(String tab, StoryFlow flow, CsrfToken csrf, List<Map<String, Object>> jobs) {}

   public  record Page(String tab, StoryFlow flow, CsrfToken csrf, List<Map<String, Object>> jobs,
                List<Map<String, Object>> tonies, Map<String, Object> destination,
                MediaTools.Preview preview, Audio audio, List<Audio> audioItems, String query, String sort,
                String notice, boolean configured, boolean busy) {}

    @GetMapping("/stories")
    String start(HttpSession session) {
        StoryFlow flow = StoryFlow.create(session);
        return redirect("library", flow);
    }

    @GetMapping("/stories/tonies")
    String tonies(@RequestParam("flow") String id, HttpSession session, CsrfToken csrf,
                  Model model) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        if (!credentials.configured()) return redirect("account", flow);
        String selectedKey = flow.tonie;
        List<Map<String, Object>> list;
        String notice = "";
        try {
            list = tonies.list();
        } catch (IOException error) {
            list = List.of();
            notice = Objects.toString(error.getMessage(), "Could not connect to Tonie.");
        }
        Map<String, Object> destination = null;
        for (Map<String, Object> item : list)
            if (Objects.equals(item.get("key"), selectedKey)) destination = item;
        if (destination == null) {
            synchronized (flow) {
                if (flow.tonie.equals(selectedKey)) flow.tonie = "";
            }
        }
        return page("tonies", flow, csrf, list, destination, List.of(), "", "recent", notice, model);
    }

    @GetMapping("/stories/library")
    String library(@RequestParam("flow") String id,
                   @RequestParam(value = "q", defaultValue = "") String query,
                   @RequestParam(value = "sort", defaultValue = "recent") String sort,
                   HttpSession session, CsrfToken csrf, Model model) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        if (query.length() > 200) throw new Problem(400, "Search terms must contain at most 200 characters.");
        return page("library", flow, csrf, List.of(), null, library.list(query.trim(), sort),
                query, sort, "", model);
    }

    @GetMapping("/stories/import")
    String importPage(@RequestParam("flow") String id,
                      @RequestParam(value = "imported", defaultValue = "false") boolean imported,
                      HttpSession session, CsrfToken csrf, Model model) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        if (imported && flow.importCompleted) model.addAttribute("message", "MP3 saved to your library.");
        return page("import", flow, csrf, List.of(), null, List.of(), "", "recent", "", model);
    }

    @GetMapping("/stories/youtube")
    String youtube(@RequestParam("flow") String id, HttpSession session, CsrfToken csrf,
                   Model model) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        return page("youtube", flow, csrf, List.of(), null, List.of(), "", "recent", "", model);
    }

    @GetMapping("/stories/account")
    String account(@RequestParam("flow") String id, HttpSession session, CsrfToken csrf,
                   Model model) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        return page("account", flow, csrf, List.of(), null, List.of(), "", "recent", "", model);
    }

    @GetMapping("/stories/jobs")
    String jobFragment(@RequestParam("flow") String id,
                       @RequestParam(value = "tab", defaultValue = "tonies") String tab,
                       HttpSession session, CsrfToken csrf,
                       Model model) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        if (!List.of("tonies", "library", "import", "youtube", "account").contains(tab))
            throw new Problem(400, "Invalid page.");
        model.addAttribute("panel", new JobPanel(tab, flow, csrf, jobs.list()));
        return "story-jobs";
    }

    @PostMapping("/stories/account")
    String saveAccount(@RequestParam("flow") String id, @RequestParam("username") String username,
                       @RequestParam("password") String password, HttpSession session) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        synchronized (jobs) {
            if (jobs.busy()) throw new Problem(409, "Wait for the current job before changing credentials.");
            credentials.save(username, password);
        }
        synchronized (flow) { flow.tonie = ""; }
        return redirect("tonies", flow);
    }

    @PostMapping("/stories/preview")
    String preview(@RequestParam("flow") String id, @RequestParam("url") String url,
                   HttpSession session) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        long generation;
        synchronized (flow) {
            generation = ++flow.previewGeneration;
            flow.preview = null;
            flow.audioId = "";
            flow.youtubeJobId = "";
        }
        MediaTools.Preview preview = media.preview(url);
        synchronized (flow) {
            if (flow.previewGeneration != generation)
                throw new Problem(409, "The selected story changed while the video was being previewed.");
            flow.preview = preview;
        }
        return redirect("youtube", flow);
    }

    @PostMapping("/stories/clear-preview")
    @ResponseBody
    ResponseEntity<Void> clearPreview(@RequestParam("flow") String id, HttpSession session) {
        StoryFlow flow = StoryFlow.require(session, id);
        synchronized (flow) {
            flow.previewGeneration++;
            flow.preview = null;
            flow.youtubeJobId = "";
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/stories/next-video")
    String nextVideo(@RequestParam("flow") String id, HttpSession session) {
        StoryFlow flow = StoryFlow.require(session, id);
        synchronized (flow) {
            flow.previewGeneration++;
            flow.preview = null;
            flow.audioId = "";
            flow.dismissedJob = flow.youtubeJobId;
            flow.youtubeJobId = "";
        }
        return redirect("youtube", flow);
    }

    @PostMapping("/stories/select-audio")
    String selectAudio(@RequestParam("flow") String id, @RequestParam("audio") String audioId,
                       HttpSession session) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        library.get(audioId);
        synchronized (flow) {
            flow.previewGeneration++;
            flow.audioId = audioId;
            flow.preview = null;
        }
        return redirect("tonies", flow);
    }

    @PostMapping("/stories/select-tonie")
    String selectTonie(@RequestParam("flow") String id, @RequestParam("tonie") String key,
                       HttpSession session) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        tonies.destination(key);
        synchronized (flow) { flow.tonie = key; }
        return redirect("tonies", flow);
    }

    @PostMapping("/stories/import")
    String importAudio(@RequestParam("flow") String id,
                       @RequestParam(value = "file", required = false) MultipartFile file,
                       HttpSession session) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        imports.importAudio(file);
        flow.importCompleted = true;
        return redirect("import", flow) + "&imported=true";
    }

    @PostMapping("/stories/delete-audio")
    String deleteAudio(@RequestParam("flow") String id, @RequestParam("audio") String audioId,
                       HttpSession session, RedirectAttributes redirect) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        synchronized (jobs) {
            if (jobs.busy()) throw new Problem(409, "Wait for the active operation before deleting audio.");
            library.delete(audioId);
        }
        synchronized (flow) {
            if (flow.audioId.equals(audioId)) flow.audioId = "";
        }
        redirect.addFlashAttribute("message", "Saved MP3 deleted. Chapters already uploaded to Tonies were not removed.");
        return redirect("library", flow);
    }

    @PostMapping("/stories/delete-chapter")
    String deleteChapter(@RequestParam("flow") String id, @RequestParam("tonie") String key,
                         @RequestParam("revision") String revision, @RequestParam("position") int position,
                         HttpSession session, RedirectAttributes redirect) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        synchronized (jobs) {
            if (jobs.busy()) throw new Problem(409, "Wait for the current job before deleting a chapter.");
            tonies.deleteChapter(key, revision, position);
        }
        redirect.addFlashAttribute("message", "Chapter deleted.");
        return redirect("tonies", flow);
    }

    @PostMapping("/stories/upload")
    String upload(@RequestParam("flow") String id, @RequestParam("title") String title,
                  @RequestParam("tonie") String key, @RequestParam("revision") String revision,
                  @RequestParam("position") int position, @RequestParam("source") String source,
                  HttpSession session) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        synchronized (flow) {
            if (!flow.tonie.equals(key)) throw new Problem(409, "Choose a Creative Tonie and review it again.");
            String selectedSource = flow.preview == null ? "audio:" + flow.audioId : "video:" + flow.preview.id();
            if (!selectedSource.equals(source))
                throw new Problem(409, "The selected story changed. Review it again before uploading.");
            String url = flow.preview == null ? "" : flow.preview.url();
            jobs.start(audioJobs.create(new JobRequest(url, flow.audioId, "upload", title, key, revision, position)));
        }
        return redirect("tonies", flow);
    }

    @PostMapping("/stories/download")
    String download(@RequestParam("flow") String id, HttpSession session) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        synchronized (flow) {
            if (flow.preview == null) throw new Problem(400, "Preview a YouTube video first.");
            Map<String, Object> started = jobs.start(audioJobs.create(
                    new JobRequest(flow.preview.url(), "", "library", flow.preview.title(), "", "", 0)));
            flow.youtubeJobId = Objects.toString(started.get("id"), "");
        }
        return redirect("youtube", flow);
    }

    @PostMapping("/stories/dismiss-job")
    String dismiss(@RequestParam("flow") String id, @RequestParam("job") String job,
                   @RequestParam("tab") String tab, HttpSession session) {
        StoryFlow flow = StoryFlow.require(session, id);
        if (!List.of("tonies", "library", "import", "youtube", "account").contains(tab))
            throw new Problem(400, "Invalid page.");
        synchronized (flow) { flow.dismissedJob = job; }
        return redirect(tab, flow);
    }

    private String page(String tab, StoryFlow flow, CsrfToken csrf, List<Map<String, Object>> characters,
                        Map<String, Object> destination, List<Audio> items, String query,
                        String sort, String notice, Model model) throws Exception {
        MediaTools.Preview preview;
        String selectedId;
        synchronized (flow) {
            preview = flow.preview;
            selectedId = flow.audioId;
        }
        Audio selected = null;
        if (!selectedId.isEmpty()) {
            try {
                selected = library.get(selectedId);
            } catch (Problem error) {
                if (error.status != 404) throw error;
                synchronized (flow) {
                    if (flow.audioId.equals(selectedId)) flow.audioId = "";
                }
                notice = "The selected story is no longer in the library. Choose another story.";
            }
        }
        model.addAttribute("page", new Page(tab, flow, csrf, jobs.list(), characters, destination,
                preview, selected, items, query, sort, notice, credentials.configured(), jobs.busy()));
        return "story-page";
    }

    static String redirect(String tab, StoryFlow flow) {
        return "redirect:/stories/" + tab + "?flow=" + flow.id;
    }

    @ExceptionHandler(Problem.class)
    @ResponseBody
    String problem(Problem error, HttpServletResponse response) {
        response.setStatus(error.status);
        return errorPage(response, error.getMessage());
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    @ResponseBody
    String oversized(HttpServletResponse response) {
        response.setStatus(HttpStatus.PAYLOAD_TOO_LARGE.value());
        return errorPage(response, "MP3 files must be at most 250 MiB.");
    }

    @ExceptionHandler({MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class,
            MultipartException.class})
    @ResponseBody
    String invalid(HttpServletResponse response) {
        response.setStatus(HttpStatus.BAD_REQUEST.value());
        return errorPage(response, "Check the form and try again.");
    }

    @ExceptionHandler(Exception.class)
    @ResponseBody
    String failure(Exception error, HttpServletResponse response) {
        LOG.error("Story page request failed", error);
        response.setStatus(HttpStatus.BAD_GATEWAY.value());
        String message = error instanceof IOException && !(error instanceof FileStore.Failure)
                ? Objects.toString(error.getMessage(), "The operation failed.")
                : "The operation failed. Check the server log.";
        return errorPage(response, message);
    }

    private static String errorPage(HttpServletResponse response, String message) {
        response.setContentType("text/html;charset=UTF-8");
        return document(html(head(title("Storybook error"), link().withRel("stylesheet").withHref("/assets/app.css")),
                body(header(a("storybook").withClass("brand").withHref("/stories")),
                        main(div(h1("Something went wrong"), p(message).withClass("notice"),
                                button("Go back").withType("button").attr("onclick", "history.back()"),
                                a("Start a new story").withHref("/stories").withClass("button"))))));
    }
}
