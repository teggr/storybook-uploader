package io.github.teggr.storybook.web.youtube;

import io.github.teggr.storybook.flows.StoryFlow;
import io.github.teggr.storybook.utils.jobs.JobRequest;
import io.github.teggr.storybook.utils.jobs.Jobs;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.web.StoryPageSupport;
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

    @GetMapping("/stories/youtube")
    String youtube(@RequestParam("flow") String id, HttpSession session, CsrfToken csrf,
                   Model model) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        return pages.show("youtube", flow, csrf, List.of(), null, List.of(), "", "recent", "", model);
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
        return StoryPageSupport.redirect("youtube", flow);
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
        return StoryPageSupport.redirect("youtube", flow);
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
        return StoryPageSupport.redirect("youtube", flow);
    }
}
