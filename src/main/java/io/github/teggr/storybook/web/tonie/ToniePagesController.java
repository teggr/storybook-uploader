package io.github.teggr.storybook.web.tonie;

import io.github.teggr.storybook.library.Audio;
import io.github.teggr.storybook.library.internal.LibraryService;
import io.github.teggr.storybook.tonie.Tonies;
import io.github.teggr.storybook.tonie.TonieJobs;
import io.github.teggr.storybook.tonie.internal.Credentials;
import io.github.teggr.storybook.utils.jobs.JobRequest;
import io.github.teggr.storybook.utils.jobs.Jobs;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.web.StoryPageSupport;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.SessionAttributes;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@SessionAttributes("tonieSession")
public class ToniePagesController {
    private final Credentials credentials;
    private final Tonies tonies;
    private final Jobs jobs;
    private final TonieJobs tonieJobs;
    private final LibraryService library;
    private final StoryPageSupport pages;

    public ToniePagesController(Credentials credentials, Tonies tonies, Jobs jobs, TonieJobs tonieJobs,
                                LibraryService library, StoryPageSupport pages) {
        this.credentials = credentials;
        this.tonies = tonies;
        this.jobs = jobs;
        this.tonieJobs = tonieJobs;
        this.library = library;
        this.pages = pages;
    }

    @ModelAttribute("tonieSession")
    TonieSession tonieSession() {
        return new TonieSession();
    }

    @GetMapping("/tonies")
    String tonies(@ModelAttribute(value = "tonieSession", binding = false) TonieSession session,
                  CsrfToken csrf, Model model) throws Exception {
        if (!credentials.configured()) return StoryPageSupport.redirect("account");
        String selectedKey;
        String selectedAudioId;
        long selectionRevision;
        synchronized (session) {
            selectedKey = session.selectedTonie;
            selectedAudioId = session.selectedAudioId;
            selectionRevision = session.selectionRevision;
        }
        List<Map<String, Object>> characters;
        String notice = "";
        try {
            characters = tonies.list();
        } catch (IOException error) {
            characters = List.of();
            notice = Objects.toString(error.getMessage(), "Could not connect to Tonie.");
        }
        Map<String, Object> destination = null;
        for (Map<String, Object> item : characters)
            if (Objects.equals(item.get("key"), selectedKey)) destination = item;
        if (destination == null) {
            synchronized (session) {
                if (session.selectedTonie.equals(selectedKey)) session.selectedTonie = "";
            }
        }
        Audio selectedAudio = null;
        if (!selectedAudioId.isEmpty()) {
            try {
                selectedAudio = library.get(selectedAudioId);
            } catch (Problem error) {
                if (error.status != 404) throw error;
                synchronized (session) {
                    if (session.selectionRevision == selectionRevision
                            && session.selectedAudioId.equals(selectedAudioId)) {
                        session.selectedAudioId = "";
                        session.selectionRevision++;
                    }
                    selectionRevision = session.selectionRevision;
                }
                notice = "The selected story is no longer in the library. Choose another story.";
            }
        }
        return pages.show("tonies", csrf, characters, destination,
                TonieJobsComponent.renderPanel(jobPanel(session, csrf)),
                library.list("", "recent"), "", "recent", notice, null, selectedAudio, selectionRevision, model);
    }

    @GetMapping("/tonies/jobs")
    String jobFragment(@ModelAttribute(value = "tonieSession", binding = false) TonieSession session,
                       CsrfToken csrf, Model model) throws Exception {
        model.addAttribute("panel", jobPanel(session, csrf));
        return "tonie-jobs";
    }

    @PostMapping("/tonies/jobs/dismiss")
    String dismissJob(@ModelAttribute(value = "tonieSession", binding = false) TonieSession session,
                      @RequestParam("job") String job) {
        synchronized (session) {
            if (!session.jobId.equals(job)) throw new Problem(400, "Invalid job.");
            session.dismissedJob = job;
        }
        return StoryPageSupport.redirect("tonies");
    }

    @GetMapping("/tonies/account")
    String account(CsrfToken csrf, Model model) {
        return pages.show("account", csrf, List.of(), null, null, List.of(), "", "recent", "",
                null, null, 0, model);
    }

    @PostMapping("/tonies/account")
    String saveAccount(@ModelAttribute(value = "tonieSession", binding = false) TonieSession session,
                       @RequestParam("username") String username,
                       @RequestParam("password") String password) throws Exception {
        synchronized (jobs) {
            if (jobs.busy()) throw new Problem(409, "Wait for the current job before changing credentials.");
            credentials.save(username, password);
        }
        synchronized (session) { session.selectedTonie = ""; }
        return StoryPageSupport.redirect("tonies");
    }

    @PostMapping("/tonies/select-tonie")
    String selectTonie(@ModelAttribute(value = "tonieSession", binding = false) TonieSession session,
                       @RequestParam("tonie") String key) throws Exception {
        tonies.destination(key);
        synchronized (session) { session.selectedTonie = key; }
        return StoryPageSupport.redirect("tonies");
    }

    @PostMapping("/tonies/select-audio")
    String selectAudio(@ModelAttribute(value = "tonieSession", binding = false) TonieSession session,
                       @RequestParam("audio") String audioId) throws Exception {
        library.get(audioId);
        synchronized (session) {
            session.selectedAudioId = audioId;
            session.selectionRevision++;
        }
        return StoryPageSupport.redirect("tonies");
    }

    @PostMapping("/tonies/delete-chapter")
    String deleteChapter(@RequestParam("tonie") String key,
                         @RequestParam("revision") String revision, @RequestParam("position") int position,
                         RedirectAttributes redirect) throws Exception {
        synchronized (jobs) {
            if (jobs.busy()) throw new Problem(409, "Wait for the current job before deleting a chapter.");
            tonies.deleteChapter(key, revision, position);
        }
        redirect.addFlashAttribute("message", "Chapter deleted.");
        return StoryPageSupport.redirect("tonies");
    }

    @PostMapping("/tonies/upload")
    String upload(@ModelAttribute(value = "tonieSession", binding = false) TonieSession session,
                  @RequestParam("title") String title,
                  @RequestParam("tonie") String key, @RequestParam("revision") String revision,
                  @RequestParam("position") int position, @RequestParam("source") String source,
                  @RequestParam("selectionRevision") long selectionRevision) throws Exception {
        synchronized (session) {
            if (!session.selectedTonie.equals(key))
                throw new Problem(409, "Choose a Creative Tonie and review it again.");
            String selectedSource = "audio:" + session.selectedAudioId;
            if (session.selectionRevision != selectionRevision || session.selectedAudioId.isEmpty()
                    || !selectedSource.equals(source))
                throw new Problem(409, "The selected story changed. Review it again before uploading.");
            library.get(session.selectedAudioId);
            Map<String, Object> started = jobs.start(tonieJobs.create(
                    new JobRequest("", session.selectedAudioId, "upload", title, key, revision, position)));
            session.jobId = Objects.toString(started.get("id"), "");
            session.dismissedJob = "";
        }
        return StoryPageSupport.redirect("tonies");
    }

    private TonieJobsComponent.Panel jobPanel(TonieSession session, CsrfToken csrf) throws Exception {
        String jobId;
        String dismissedJob;
        synchronized (session) {
            jobId = session.jobId;
            dismissedJob = session.dismissedJob;
        }
        Map<String, Object> job = jobId.isEmpty() ? Map.of() : jobs.list().stream()
                .filter(item -> jobId.equals(Objects.toString(item.get("id"), "")))
                .findFirst().orElse(Map.of());
        return new TonieJobsComponent.Panel(csrf, job, dismissedJob);
    }
}
