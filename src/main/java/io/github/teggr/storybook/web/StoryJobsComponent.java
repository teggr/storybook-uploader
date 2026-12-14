package io.github.teggr.storybook.web;

import io.github.teggr.j2html.toolkit.templates.HtmlComponent;
import io.github.teggr.j2html.toolkit.templates.HtmlTemplate;
import io.github.teggr.j2html.toolkit.templates.RenderContext;
import io.github.teggr.storybook.utils.Values;
import io.github.teggr.storybook.utils.jobs.Protocol;
import io.github.teggr.storybook.web.StoryController.JobPanel;

import java.util.Map;
import j2html.tags.DomContent;
import org.springframework.stereotype.Component;

import static io.github.teggr.j2html.toolkit.integration.htmx.HtmxAttributes.*;
import static j2html.TagCreator.*;

@Component
@HtmlTemplate("story-jobs")
public class StoryJobsComponent implements HtmlComponent {
    @Override
    public DomContent render(RenderContext context) {
        return renderPanel(context.require("panel", StoryController.JobPanel.class));
    }

    static DomContent renderPanel(StoryController.JobPanel panel) {
        Map<String, Object> job = panel.jobs().isEmpty() ? Map.of() : panel.jobs().get(0);
        String id = Values.text(job, "id"), stage = Values.text(job, "stage");
        boolean youtubeLibraryJob = "youtube".equals(panel.tab())
                && id.equals(panel.flow().youtubeJobId)
                && "library".equals(Values.text(job, "mode"));
        boolean terminal = Protocol.terminal(stage);
        var result = div().withId("job-panel")
                .attr("data-job-id", id).attr("data-job-stage", stage)
                .attr(hxGet("/stories/jobs?flow=" + panel.flow().id + "&tab=" + panel.tab()))
                .attr(hxTrigger(id.isEmpty() || terminal ? "every 15s" : "every 1s")).attr(hxSwap("outerHTML"))
                .attr("aria-live", "polite");
        if (job.isEmpty()) return result;
        if (terminal && !youtubeLibraryJob && id.equals(panel.flow().dismissedJob)) return result;
        int percent = job.get("percent") instanceof Number number ? number.intValue() : -1;
        var card = div().withClass("job-card");
        card.with(div(h2(Values.text(job, "title") + " | " + stage.replace('_', ' ')),
                iff(terminal && !youtubeLibraryJob, form(
                        StoryPageComponent.hidden("flow", panel.flow().id),
                        StoryPageComponent.hidden(panel.csrf().getParameterName(), panel.csrf().getToken()),
                        StoryPageComponent.hidden("job", id),
                        StoryPageComponent.hidden("tab", panel.tab()),
                        button("Dismiss").withType("submit"))
                        .withMethod("post").withAction("/stories/dismiss-job"))).withClass("row"));
        if (!terminal) {
            card.with(iff(percent >= 0, p(percent + "%").withClass("body")));
            var bar = progress().withMax("100").attr("aria-label", "Job progress");
            if (percent >= 0) bar.withValue(Integer.toString(percent));
            card.with(bar);
        } else if (Protocol.COMPLETE.equals(stage)) {
            card.with(p("library".equals(Values.text(job, "mode"))
                    ? "Downloaded and saved to your library."
                    : "Uploaded and chapter order verified. Tonie may still be transcoding; sync your Toniebox afterwards.")
                    .withClass("body"));
        }
        if (youtubeLibraryJob && Protocol.COMPLETE.equals(stage)) {
            card.with(div(a("Go to library")
                                    .withHref("/stories/library?flow=" + panel.flow().id)
                                    .withClass("button primary"),
                            form(StoryPageComponent.hidden("flow", panel.flow().id),
                                    StoryPageComponent.hidden(panel.csrf().getParameterName(), panel.csrf().getToken()),
                                    button("Next video").withType("submit"))
                                    .withMethod("post").withAction("/stories/next-video").withClass("inline-form"))
                    .withClass("actions"));
        } else if (youtubeLibraryJob && (Protocol.FAILED.equals(stage) || Protocol.INTERRUPTED.equals(stage))
                && panel.flow().preview != null) {
            card.with(form(StoryPageComponent.hidden("flow", panel.flow().id),
                            StoryPageComponent.hidden(panel.csrf().getParameterName(), panel.csrf().getToken()),
                            button("Retry").withType("submit").withClass("primary"))
                    .withMethod("post").withAction("/stories/download").withClass("inline-form"));
        }
        if (!Values.text(job, "error").isEmpty()) card.with(p(Values.text(job, "error")).withClass("notice"));
        if (!Values.text(job, "warning").isEmpty()) card.with(p(Values.text(job, "warning")).withClass("notice"));
        return result.with(card);
    }
}
