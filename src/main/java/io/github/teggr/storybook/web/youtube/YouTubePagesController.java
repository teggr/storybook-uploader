package io.github.teggr.storybook.web.youtube;

import io.github.teggr.storybook.utils.jobs.JobRequest;
import io.github.teggr.storybook.utils.jobs.Jobs;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.web.StoryPageSupport;
import io.github.teggr.storybook.web.VideoPreview;
import io.github.teggr.storybook.youtube.Preview;
import io.github.teggr.storybook.youtube.YouTube;
import io.github.teggr.storybook.youtube.YouTubeJobs;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.SessionAttributes;

@Controller
@SessionAttributes("youtubeSession")
public class YouTubePagesController {
    
    private final YouTube media;
    private final Jobs jobs;
    private final YouTubeJobs youtubeJobs;
    private final StoryPageSupport pages;

    public YouTubePagesController(YouTube media, Jobs jobs, YouTubeJobs youtubeJobs, StoryPageSupport pages) {
        this.media = media;
        this.jobs = jobs;
        this.youtubeJobs = youtubeJobs;
        this.pages = pages;
    }

    @ModelAttribute("youtubeSession")
    YouTubeSession youtubeSession() {
        return new YouTubeSession();
    }

    @GetMapping("/youtube")
    String youtube(@ModelAttribute(value = "youtubeSession", binding = false) YouTubeSession session,
                   CsrfToken csrf, Model model) throws Exception {
        VideoPreview preview;
        long revision;
        synchronized (session) {
            preview = session.preview;
            revision = session.previewRevision;
        }
        return pages.show("youtube", csrf, List.of(), null,
                YouTubeJobsComponent.renderPanel(jobPanel(session, csrf)),
                List.of(), "", "recent", "", preview, null, revision, model);
    }

    @GetMapping("/youtube/jobs")
    String jobFragment(@ModelAttribute(value = "youtubeSession", binding = false) YouTubeSession session,
                       CsrfToken csrf, Model model) throws Exception {
        model.addAttribute("panel", jobPanel(session, csrf));
        return "youtube-jobs";
    }

    @PostMapping("/youtube/preview")
    String preview(@ModelAttribute(value = "youtubeSession", binding = false) YouTubeSession session,
                   @RequestParam("url") String url) throws Exception {
        long generation;
        synchronized (session) {
            generation = ++session.previewRevision;
            session.preview = null;
            session.jobId = "";
        }
        Preview preview = media.preview(url);
        synchronized (session) {
            if (session.previewRevision != generation)
                throw new Problem(409, "The selected story changed while the video was being previewed.");
            session.preview = new VideoPreview(preview.id(), preview.url(), preview.title(),
                    preview.creator(), preview.duration());
        }
        return StoryPageSupport.redirect("youtube");
    }

    @PostMapping("/youtube/clear-preview")
    @ResponseBody
    ResponseEntity<Void> clearPreview(@ModelAttribute(value = "youtubeSession", binding = false) YouTubeSession session,
                                      @RequestParam("selectionRevision") long revision) {
        synchronized (session) {
            requireRevision(session, revision);
            session.previewRevision++;
            session.preview = null;
            session.jobId = "";
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/youtube/next-video")
    String nextVideo(@ModelAttribute(value = "youtubeSession", binding = false) YouTubeSession session,
                     @RequestParam("selectionRevision") long revision) {
        synchronized (session) {
            requireRevision(session, revision);
            session.previewRevision++;
            session.preview = null;
            session.jobId = "";
        }
        return StoryPageSupport.redirect("youtube");
    }

    @PostMapping("/youtube/download")
    String download(@ModelAttribute(value = "youtubeSession", binding = false) YouTubeSession session,
                    @RequestParam("selectionRevision") long revision) throws Exception {
        synchronized (session) {
            requireRevision(session, revision);
            VideoPreview preview = session.preview;
            if (preview == null) throw new Problem(400, "Preview a YouTube video first.");
            Map<String, Object> started = jobs.start(youtubeJobs.create(
                    new JobRequest(preview.url(), "", "library", preview.title(), "", "", 0)));
            session.jobId = Objects.toString(started.get("id"), "");
        }
        return StoryPageSupport.redirect("youtube");
    }

    private YouTubeJobsComponent.Panel jobPanel(YouTubeSession session, CsrfToken csrf) throws Exception {
        String jobId;
        boolean hasPreview;
        long revision;
        synchronized (session) {
            jobId = session.jobId;
            hasPreview = session.preview != null;
            revision = session.previewRevision;
        }
        Map<String, Object> job = jobId.isEmpty() ? Map.of() : jobs.list().stream()
                .filter(item -> jobId.equals(Objects.toString(item.get("id"), "")))
                .findFirst().orElse(Map.of());
        return new YouTubeJobsComponent.Panel(csrf, job, hasPreview, revision);
    }

    private static void requireRevision(YouTubeSession session, long revision) {
        if (session.previewRevision != revision)
            throw new Problem(409, "The selected story changed. Review it again before continuing.");
    }
}
