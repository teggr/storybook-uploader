package io.github.teggr.storybook.web.youtube;

import io.github.teggr.storybook.utils.jobs.JobRequest;
import io.github.teggr.storybook.utils.jobs.Jobs;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.web.StoryPageSupport;
import io.github.teggr.storybook.web.StorySelection;
import io.github.teggr.storybook.web.StorySession;
import io.github.teggr.storybook.youtube.AudioJobs;
import io.github.teggr.storybook.youtube.media.MediaTools;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

@Controller
public class YouTubePagesController {
    private final MediaTools media;
    private final Jobs jobs;
    private final AudioJobs audioJobs;
    private final StoryPageSupport pages;

    public YouTubePagesController(MediaTools media, Jobs jobs, AudioJobs audioJobs, StoryPageSupport pages) {
        this.media = media;
        this.jobs = jobs;
        this.audioJobs = audioJobs;
        this.pages = pages;
    }

    @GetMapping("/youtube")
    String youtube(@RequestParam("flow") String id, HttpSession session, CsrfToken csrf,
                   Model model) throws Exception {
        StorySession.require(session, id);
        return pages.show("youtube", id, session, csrf, List.of(), null,
                YouTubeJobsComponent.renderPanel(jobPanel(id, session, csrf)),
                List.of(), "", "recent", "", model);
    }

    @GetMapping("/youtube/jobs")
    String jobFragment(@RequestParam("flow") String id, HttpSession session,
                       CsrfToken csrf, Model model) throws Exception {
        StorySession.require(session, id);
        model.addAttribute("panel", jobPanel(id, session, csrf));
        return "youtube-jobs";
    }

    @PostMapping("/youtube/preview")
    String preview(@RequestParam("flow") String id, @RequestParam("url") String url,
                   HttpSession session) throws Exception {
        StorySession.require(session, id);
        StorySelection selection = StorySelection.get(session);
        long generation;
        synchronized (session) {
            generation = ++selection.revision;
            selection.video = null;
            selection.audioId = "";
            YouTubeFlow.get(session).jobId = "";
        }
        MediaTools.Preview preview = media.preview(url);
        synchronized (session) {
            if (selection.revision != generation)
                throw new Problem(409, "The selected story changed while the video was being previewed.");
            selection.video = new StorySelection.Video(preview.id(), preview.url(), preview.title(),
                    preview.creator(), preview.duration());
        }
        return StoryPageSupport.redirect("youtube", id);
    }

    @PostMapping("/youtube/clear-preview")
    @ResponseBody
    ResponseEntity<Void> clearPreview(@RequestParam("flow") String id,
                                      @RequestParam("selectionRevision") long revision, HttpSession session) {
        StorySession.require(session, id);
        synchronized (session) {
            StorySelection selection = StorySelection.get(session);
            requireRevision(selection, revision);
            selection.revision++;
            selection.video = null;
            YouTubeFlow.get(session).jobId = "";
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/youtube/next-video")
    String nextVideo(@RequestParam("flow") String id, @RequestParam("selectionRevision") long revision,
                     HttpSession session) {
        StorySession.require(session, id);
        synchronized (session) {
            StorySelection selection = StorySelection.get(session);
            requireRevision(selection, revision);
            YouTubeFlow youtube = YouTubeFlow.get(session);
            selection.revision++;
            selection.video = null;
            selection.audioId = "";
            youtube.jobId = "";
        }
        return StoryPageSupport.redirect("youtube", id);
    }

    @PostMapping("/youtube/download")
    String download(@RequestParam("flow") String id, @RequestParam("selectionRevision") long revision,
                    HttpSession session) throws Exception {
        StorySession.require(session, id);
        synchronized (session) {
            StorySelection selection = StorySelection.get(session);
            requireRevision(selection, revision);
            StorySelection.Video preview = selection.video;
            if (preview == null) throw new Problem(400, "Preview a YouTube video first.");
            Map<String, Object> started = jobs.start(audioJobs.create(
                    new JobRequest(preview.url(), "", "library", preview.title(), "", "", 0)));
            YouTubeFlow.get(session).jobId = Objects.toString(started.get("id"), "");
        }
        return StoryPageSupport.redirect("youtube", id);
    }

    private YouTubeJobsComponent.Panel jobPanel(String flow, HttpSession session, CsrfToken csrf) throws Exception {
        String jobId;
        boolean hasPreview;
        long revision;
        synchronized (session) {
            jobId = YouTubeFlow.get(session).jobId;
            StorySelection selection = StorySelection.get(session);
            hasPreview = selection.video != null;
            revision = selection.revision;
        }
        Map<String, Object> job = jobId.isEmpty() ? Map.of() : jobs.list().stream()
                .filter(item -> jobId.equals(Objects.toString(item.get("id"), "")))
                .findFirst().orElse(Map.of());
        return new YouTubeJobsComponent.Panel(flow, csrf, job, hasPreview, revision);
    }

    private static void requireRevision(StorySelection selection, long revision) {
        if (selection.revision != revision)
            throw new Problem(409, "The selected story changed. Review it again before continuing.");
    }
}
