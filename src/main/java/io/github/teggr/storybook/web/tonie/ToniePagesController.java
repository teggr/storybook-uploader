package io.github.teggr.storybook.web.tonie;

import io.github.teggr.storybook.tonie.Tonies;
import io.github.teggr.storybook.tonie.internal.Credentials;
import io.github.teggr.storybook.utils.jobs.JobRequest;
import io.github.teggr.storybook.utils.jobs.Jobs;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.web.StoryPageSupport;
import io.github.teggr.storybook.web.StorySelection;
import io.github.teggr.storybook.web.StorySession;
import io.github.teggr.storybook.youtube.AudioJobs;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class ToniePagesController {
    private final Credentials credentials;
    private final Tonies tonies;
    private final Jobs jobs;
    private final AudioJobs audioJobs;
    private final StoryPageSupport pages;

    public ToniePagesController(Credentials credentials, Tonies tonies, Jobs jobs, AudioJobs audioJobs,
                                StoryPageSupport pages) {
        this.credentials = credentials;
        this.tonies = tonies;
        this.jobs = jobs;
        this.audioJobs = audioJobs;
        this.pages = pages;
    }

    @GetMapping("/tonies")
    String tonies(@RequestParam("flow") String id, HttpSession session, CsrfToken csrf,
                  Model model) throws Exception {
        StorySession.require(session, id);
        if (!credentials.configured()) return StoryPageSupport.redirect("account", id);
        String selectedKey;
        synchronized (session) { selectedKey = TonieFlow.get(session).selected; }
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
            synchronized (session) {
                if (TonieFlow.get(session).selected.equals(selectedKey)) TonieFlow.get(session).selected = "";
            }
        }
        return pages.show("tonies", id, session, csrf, list, destination,
                TonieJobsComponent.renderPanel(jobPanel(id, session, csrf)),
                List.of(), "", "recent", notice, model);
    }

    @GetMapping("/tonies/jobs")
    String jobFragment(@RequestParam("flow") String id, HttpSession session,
                       CsrfToken csrf, Model model) throws Exception {
        StorySession.require(session, id);
        model.addAttribute("panel", jobPanel(id, session, csrf));
        return "tonie-jobs";
    }

    @PostMapping("/tonies/jobs/dismiss")
    String dismissJob(@RequestParam("flow") String id, @RequestParam("job") String job,
                      HttpSession session) {
        StorySession.require(session, id);
        synchronized (session) {
            TonieFlow flow = TonieFlow.get(session);
            if (!flow.jobId.equals(job)) throw new Problem(400, "Invalid job.");
            flow.dismissedJob = job;
        }
        return StoryPageSupport.redirect("tonies", id);
    }

    @GetMapping("/tonies/account")
    String account(@RequestParam("flow") String id, HttpSession session, CsrfToken csrf,
                   Model model) throws Exception {
        StorySession.require(session, id);
        return pages.show("account", id, session, csrf, List.of(), null, null, List.of(), "", "recent", "", model);
    }

    @PostMapping("/tonies/account")
    String saveAccount(@RequestParam("flow") String id, @RequestParam("username") String username,
                       @RequestParam("password") String password, HttpSession session) throws Exception {
        StorySession.require(session, id);
        synchronized (jobs) {
            if (jobs.busy()) throw new Problem(409, "Wait for the current job before changing credentials.");
            credentials.save(username, password);
        }
        synchronized (session) { TonieFlow.get(session).selected = ""; }
        return StoryPageSupport.redirect("tonies", id);
    }

    @PostMapping("/tonies/select-tonie")
    String selectTonie(@RequestParam("flow") String id, @RequestParam("tonie") String key,
                       HttpSession session) throws Exception {
        StorySession.require(session, id);
        tonies.destination(key);
        synchronized (session) { TonieFlow.get(session).selected = key; }
        return StoryPageSupport.redirect("tonies", id);
    }

    @PostMapping("/tonies/delete-chapter")
    String deleteChapter(@RequestParam("flow") String id, @RequestParam("tonie") String key,
                         @RequestParam("revision") String revision, @RequestParam("position") int position,
                         HttpSession session, RedirectAttributes redirect) throws Exception {
        StorySession.require(session, id);
        synchronized (jobs) {
            if (jobs.busy()) throw new Problem(409, "Wait for the current job before deleting a chapter.");
            tonies.deleteChapter(key, revision, position);
        }
        redirect.addFlashAttribute("message", "Chapter deleted.");
        return StoryPageSupport.redirect("tonies", id);
    }

    @PostMapping("/tonies/upload")
    String upload(@RequestParam("flow") String id, @RequestParam("title") String title,
                  @RequestParam("tonie") String key, @RequestParam("revision") String revision,
                  @RequestParam("position") int position, @RequestParam("source") String source,
                  @RequestParam("selectionRevision") long selectionRevision,
                  HttpSession session) throws Exception {
        StorySession.require(session, id);
        synchronized (session) {
            if (!TonieFlow.get(session).selected.equals(key))
                throw new Problem(409, "Choose a Creative Tonie and review it again.");
            StorySelection selection = StorySelection.get(session);
            String selectedSource = selection.video == null ? "audio:" + selection.audioId : "video:" + selection.video.id();
            if (selection.revision != selectionRevision || !selectedSource.equals(source))
                throw new Problem(409, "The selected story changed. Review it again before uploading.");
            String url = selection.video == null ? "" : selection.video.url();
            Map<String, Object> started = jobs.start(
                    audioJobs.create(new JobRequest(url, selection.audioId, "upload", title, key, revision, position)));
            TonieFlow flow = TonieFlow.get(session);
            flow.jobId = Objects.toString(started.get("id"), "");
            flow.dismissedJob = "";
        }
        return StoryPageSupport.redirect("tonies", id);
    }

    private TonieJobsComponent.Panel jobPanel(String flowId, HttpSession session, CsrfToken csrf) throws Exception {
        String jobId;
        String dismissedJob;
        synchronized (session) {
            TonieFlow flow = TonieFlow.get(session);
            jobId = flow.jobId;
            dismissedJob = flow.dismissedJob;
        }
        Map<String, Object> job = jobId.isEmpty() ? Map.of() : jobs.list().stream()
                .filter(item -> jobId.equals(Objects.toString(item.get("id"), "")))
                .findFirst().orElse(Map.of());
        return new TonieJobsComponent.Panel(flowId, csrf, job, dismissedJob);
    }
}
