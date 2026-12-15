package io.github.teggr.storybook.web.youtube;

import io.github.teggr.j2html.toolkit.templates.HtmlComponent;
import io.github.teggr.j2html.toolkit.templates.HtmlTemplate;
import io.github.teggr.j2html.toolkit.templates.RenderContext;
import io.github.teggr.storybook.utils.Values;
import io.github.teggr.storybook.utils.jobs.Protocol;
import java.util.Map;
import j2html.tags.DomContent;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Component;

import static io.github.teggr.j2html.toolkit.integration.htmx.HtmxAttributes.*;
import static j2html.TagCreator.*;

@Component
@HtmlTemplate("youtube-jobs")
public class YouTubeJobsComponent implements HtmlComponent {
    record Panel(String flowId, CsrfToken csrf, Map<String, Object> job,
                 boolean hasPreview, long selectionRevision) {}

    @Override
    public DomContent render(RenderContext context) {
        return renderPanel(context.require("panel", Panel.class));
    }

    static DomContent renderPanel(Panel panel) {
        Map<String, Object> job = panel.job();
        String id = Values.text(job, "id"), stage = Values.text(job, "stage");
        boolean terminal = Protocol.terminal(stage);
        var result = div().withId("job-panel")
                .attr("data-job-id", id).attr("data-job-stage", stage)
                .attr(hxGet("/youtube/jobs?flow=" + panel.flowId()))
                .attr(hxTrigger(id.isEmpty() || terminal ? "every 15s" : "every 1s"))
                .attr(hxSwap("outerHTML"))
                .attr("aria-live", "polite");
        if (job.isEmpty()) return result;

        int percent = job.get("percent") instanceof Number number ? number.intValue() : -1;
        var card = div().withClass("job-card");
        card.with(div(h2(Values.text(job, "title") + " | " + stage.replace('_', ' '))).withClass("row"));
        if (!terminal) {
            card.with(iff(percent >= 0, p(percent + "%").withClass("body")));
            var bar = progress().withMax("100").attr("aria-label", "Job progress");
            if (percent >= 0) bar.withValue(Integer.toString(percent));
            card.with(bar);
        } else if (Protocol.COMPLETE.equals(stage)) {
            card.with(p("Downloaded and saved to your library.").withClass("body"));
        }
        if (Protocol.COMPLETE.equals(stage)) {
            card.with(div(a("Go to library").withHref("/library?flow=" + panel.flowId())
                            .withClass("button primary"),
                    form(hidden("flow", panel.flowId()),
                            hidden(panel.csrf().getParameterName(), panel.csrf().getToken()),
                            hidden("selectionRevision", Long.toString(panel.selectionRevision())),
                            button("Next video").withType("submit"))
                            .withMethod("post").withAction("/youtube/next-video").withClass("inline-form"))
                    .withClass("actions"));
        } else if ((Protocol.FAILED.equals(stage) || Protocol.INTERRUPTED.equals(stage))
                && panel.hasPreview()) {
            card.with(form(hidden("flow", panel.flowId()),
                            hidden(panel.csrf().getParameterName(), panel.csrf().getToken()),
                            hidden("selectionRevision", Long.toString(panel.selectionRevision())),
                            button("Retry").withType("submit").withClass("primary"))
                    .withMethod("post").withAction("/youtube/download").withClass("inline-form"));
        }
        if (!Values.text(job, "error").isEmpty()) card.with(p(Values.text(job, "error")).withClass("notice"));
        if (!Values.text(job, "warning").isEmpty()) card.with(p(Values.text(job, "warning")).withClass("notice"));
        return result.with(card);
    }

    private static DomContent hidden(String name, String value) {
        return input().withType("hidden").withName(name).withValue(value);
    }
}
