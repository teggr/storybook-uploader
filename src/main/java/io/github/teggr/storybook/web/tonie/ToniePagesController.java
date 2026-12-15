package io.github.teggr.storybook.web.tonie;

import io.github.teggr.storybook.flows.StoryFlow;
import io.github.teggr.storybook.tonie.Tonies;
import io.github.teggr.storybook.tonie.internal.Credentials;
import io.github.teggr.storybook.utils.jobs.JobRequest;
import io.github.teggr.storybook.utils.jobs.Jobs;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.web.StoryPageSupport;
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

    @GetMapping("/stories/tonies")
    String tonies(@RequestParam("flow") String id, HttpSession session, CsrfToken csrf,
                  Model model) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        if (!credentials.configured()) return StoryPageSupport.redirect("account", flow);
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
        return pages.show("tonies", flow, csrf, list, destination, List.of(), "", "recent", notice, model);
    }

    @GetMapping("/stories/account")
    String account(@RequestParam("flow") String id, HttpSession session, CsrfToken csrf,
                   Model model) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        return pages.show("account", flow, csrf, List.of(), null, List.of(), "", "recent", "", model);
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
        return StoryPageSupport.redirect("tonies", flow);
    }

    @PostMapping("/stories/select-tonie")
    String selectTonie(@RequestParam("flow") String id, @RequestParam("tonie") String key,
                       HttpSession session) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        tonies.destination(key);
        synchronized (flow) { flow.tonie = key; }
        return StoryPageSupport.redirect("tonies", flow);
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
        return StoryPageSupport.redirect("tonies", flow);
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
        return StoryPageSupport.redirect("tonies", flow);
    }
}
