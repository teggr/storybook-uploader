package io.github.teggr.storybook.web.jobs;

import io.github.teggr.storybook.flows.StoryFlow;
import io.github.teggr.storybook.utils.jobs.Jobs;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.web.StoryPage;
import io.github.teggr.storybook.web.StoryPageSupport;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class JobsController {
    private static final List<String> TABS = List.of("tonies", "library", "import", "youtube", "account");
    private final Jobs jobs;

    public JobsController(Jobs jobs) {
        this.jobs = jobs;
    }

    @GetMapping("/stories/jobs")
    String jobFragment(@RequestParam("flow") String id,
                       @RequestParam(value = "tab", defaultValue = "tonies") String tab,
                       HttpSession session, CsrfToken csrf, Model model) throws Exception {
        StoryFlow flow = StoryFlow.require(session, id);
        if (!TABS.contains(tab)) throw new Problem(400, "Invalid page.");
        model.addAttribute("panel", new StoryPage.JobPanel(tab, flow, csrf, jobs.list()));
        return "story-jobs";
    }

    @PostMapping("/stories/dismiss-job")
    String dismiss(@RequestParam("flow") String id, @RequestParam("job") String job,
                   @RequestParam("tab") String tab, HttpSession session) {
        StoryFlow flow = StoryFlow.require(session, id);
        if (!TABS.contains(tab)) throw new Problem(400, "Invalid page.");
        synchronized (flow) { flow.dismissedJob = job; }
        return StoryPageSupport.redirect(tab, flow);
    }
}
