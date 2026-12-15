package io.github.teggr.storybook.web;

import io.github.teggr.j2html.toolkit.templates.HtmlComponent;
import io.github.teggr.j2html.toolkit.templates.HtmlTemplate;
import io.github.teggr.j2html.toolkit.templates.RenderContext;
import io.github.teggr.storybook.library.Audio;
import io.github.teggr.storybook.utils.Values;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import j2html.tags.DomContent;
import j2html.tags.specialized.FormTag;
import j2html.tags.specialized.InputTag;
import org.springframework.stereotype.Component;

import static j2html.TagCreator.*;

@Component
@HtmlTemplate("story-page")
public class StoryPageComponent implements HtmlComponent {
    @Override
    public DomContent render(RenderContext context) {
        StoryPage page = context.require("page", StoryPage.class);
        String title = switch (page.tab()) {
            case "tonies" -> "Creative Tonies";
            case "library" -> "Your library";
            case "import" -> "Import an MP3";
            case "youtube" -> "Add from YouTube";
            default -> "Welcome to storybook";
        };
        String subtitle = switch (page.tab()) {
            case "tonies" -> "Choose a character, then make their next story.";
            case "library" -> "Your saved stories, ready for another adventure.";
            case "import" -> "Add an MP3 to your library.";
            case "youtube" -> "Preview a video, then save it to your library.";
            default -> "Connect your Tonie account to get started.";
        };
        String message = context.find("message", String.class).orElse("");
        DomContent content = switch (page.tab()) {
            case "tonies" -> tonies(page);
            case "library" -> library(page);
            case "import" -> importPage(page, !message.isEmpty());
            case "youtube" -> youtube(page);
            default -> account(page);
        };
        return each(document(), html(
                head(meta().withCharset("utf-8"),
                        meta().withName("viewport").withContent("width=device-width, initial-scale=1, viewport-fit=cover"),
                        meta().withName("theme-color").withContent("#d6001c"),
                        meta().withName("apple-mobile-web-app-capable").withContent("yes"),
                        meta().withName("apple-mobile-web-app-title").withContent("Storybook"),
                        title(title + " - storybook"),
                        link().withRel("manifest").withHref("/assets/manifest.webmanifest"),
                        link().withRel("apple-touch-icon").withHref("/assets/apple-touch-icon.png"),
                        link().withRel("stylesheet").withHref("/assets/app.css"),
                        script().withSrc("/webjars/htmx.org/2.0.10/dist/htmx.min.js").attr("defer", ""),
                        script().withSrc("/assets/storybook.js").attr("defer", "")),
                body(header(a("storybook").withClass("brand").withHref("/"),
                                nav(linkTo(page, "library", "Library"), linkTo(page, "tonies", "Tonies"),
                                        linkTo(page, "import", "Import MP3"), linkTo(page, "youtube", "YouTube"),
                                        form(hidden(page.csrf().getParameterName(), page.csrf().getToken()),
                                                button("Sign out").withType("submit"))
                                                .withMethod("post").withAction("/logout").withClass("inline-form"))),
                        main(h1(title), p(subtitle).withClass("subtitle"),
                                iff(!message.isEmpty() && !"import".equals(page.tab()),
                                        p(message).attr("role", "status").withClass("body")),
                                iff(!page.notice().isEmpty(), p(page.notice()).attr("role", "alert").withClass("notice")),
                                iff(page.jobsPanel() != null, page.jobsPanel()),
                                content,
                                p("Your MP3s stay in your local library. Upload only audio you have permission to use.")
                                        .withClass("footnote")))).withLang("en"));
    }

    private DomContent account(StoryPage p) {
        return div(h2(p.configured() ? "Change Tonie account" : "Connect your Tonie account"),
                p("Your credentials are stored in plaintext on this computer.").withClass("body"),
                action(p, "tonies/account",
                        label("Tonie username").withFor("tonie-username"),
                        input().withType("text").withId("tonie-username").withName("username")
                                .attr("inputmode", "email").attr("autocomplete", "username").attr("maxlength", "320").isRequired(),
                        label("Tonie password").withFor("tonie-password"),
                        input().withType("password").withId("tonie-password").withName("password")
                                .attr("autocomplete", "current-password").attr("maxlength", "1024").isRequired(),
                        button("Save and connect").withType("submit").withClass("primary").withCondDisabled(p.busy())),
                iff(p.configured(), a("Cancel").withHref(url(p, "tonies")).withClass("button"))).withClass("card");
    }

    private DomContent youtube(StoryPage p) {
        var left = div(h2("Bring a new story home"),
                action(p, "youtube/preview",
                        hidden("selectionRevision", Long.toString(p.selectionRevision())),
                        label("Video link").withFor("video-url"),
                        input().withType("url").withId("video-url").withName("url")
                                .withValue(p.preview() == null ? "" : p.preview().url()).isRequired(),
                        button("Preview video").withClass("primary").withType("submit")).withId("preview-form"),
                p().withId("preview-notice").attr("role", "status").attr("aria-live", "polite").withClass("notice"),
                        p("Preview a video to check its title, channel and duration, then save it to your library.")
                                .withClass("body")).withClass("card");
        VideoPreview preview = p.preview();
        if (preview != null) {
            left.with(div(img().withSrc("/youtube/media/thumbnail?id=" + preview.id()).withAlt("Video preview")
                            .withClass("video-artwork"),
                    h3(preview.title()), p(preview.creator() + " | " + duration(preview.duration())).withClass("body"),
                    div(action(p, "youtube/download", hidden("selectionRevision", Long.toString(p.selectionRevision())),
                            button("Save to library").withType("submit").withCondDisabled(p.busy()))
                                            .withClass("inline-form")).withClass("actions"))
                    .withId("video-selection"));
        }
        return div(left, div(h2("A little more magic"),
                        p("Videos are imported into your library first.").withClass("body"),
                p("1. Paste a video link").withClass("body"), p("2. Check the preview").withClass("body"),
                        p("3. Save it to your library").withClass("body"),
                        p("When it is ready, go to your library or import another video.").withClass("body"))
                        .withClass("card")).withClass("columns");
    }

    private DomContent library(StoryPage p) {
        var filters = form(div(div(label("Search your saved stories").withFor("search"),
                                        input().withId("search").withName("q").withValue(p.query()).attr("maxlength", "200")),
                                div(label("Sort stories").withFor("sort"),
                                        select(option("Recently added").withValue("recent").withCondSelected(!"title".equals(p.sort())),
                                                option("Title").withValue("title").withCondSelected("title".equals(p.sort())))
                                                .withId("sort").withName("sort"))).withClass("columns"),
                        button("Search library").withType("submit"))
                        .withMethod("get").withAction("/library").withClass("card");
        var items = div();
        if (p.audioItems().isEmpty()) {
            if (p.query().isBlank()) {
                items.with(div(p("No stories saved yet. Import an MP3 or bring one in from YouTube.")
                                .withClass("body"),
                        div(a("Import MP3").withHref(url(p, "import")).withClass("button primary"),
                                a("Import from YouTube").withHref(url(p, "youtube")).withClass("button"))
                                .withClass("actions")).withClass("card"));
            } else {
                items.with(p("No stories match your search.").withClass("body"));
            }
        }
        for (Audio item : p.audioItems()) {
            var artwork = item.artwork()
                    ? img().withSrc("/library/media/artwork/" + item.id()).withAlt("").withClass("artwork")
                    : img().withSrc("/assets/fallback.svg").withAlt("").withClass("artwork");
            var summary = div(artwork, div(h3(item.title()),
                    p((item.creator().isEmpty() ? "" : item.creator() + " | ") + duration(item.duration())
                            + " | " + item.created().substring(0, Math.min(10, item.created().length()))).withClass("body")))
                    .withClass("story-summary");
            var controls = div(
                    audio().withSrc("/library/media/audio/" + item.id()).withPreload("none").isControls(),
                    action(p, "library/delete-audio", hidden("audio", item.id()),
                            button("Delete saved MP3").withType("submit").withCondDisabled(p.busy()))
                            .attr("onsubmit", "return confirm('Delete this saved MP3? Chapters already on Tonies are kept.')")
                            .withClass("inline-form")).withClass("actions");
            items.with(div(summary, controls).withClass("card row"));
        }
        return each(filters, items);
    }

    private DomContent importPage(StoryPage p, boolean imported) {
        if (imported) {
            return div(h2("MP3 saved to your library."),
                    p("Your story is ready.").withClass("body"),
                    div(a("Go to library").withHref(url(p, "library")).withClass("button primary"),
                            a("Import another").withHref(url(p, "import")).withClass("button"))
                            .withClass("actions")).withClass("card");
        }
        return action(p, "uploads",
                label("Choose an MP3 (up to 250 MiB)").withFor("mp3"),
                input().withId("mp3").withName("file").withType("file")
                        .withAccept(".mp3,audio/mpeg").isRequired(),
                button("Import MP3").withType("submit").withClass("primary").withCondDisabled(p.busy()),
                p().withId("import-status").attr("role", "status").attr("aria-live", "polite"))
                .withId("import-form").attr("enctype", "multipart/form-data").withClass("card");
    }

    private DomContent tonies(StoryPage p) {
        var characters = div(h2("Your characters"),
                p(p.tonies().isEmpty() ? "No Creative Tonies were found for this account." : "Choose a Creative Tonie.")
                        .withClass("body"),
                a("Refresh").withHref(url(p, "tonies")).withClass("button"),
                a("Account").withHref(url(p, "account")).withClass("button")).withClass("card");
        for (Map<String, Object> tonie : p.tonies()) {
            String key = Values.text(tonie, "key");
            boolean selected = p.destination() != null && key.equals(Values.text(p.destination(), "key"));
            double used = number(tonie, "used"), total = used + number(tonie, "remaining");
            var tile = div(div(div(h3(Values.text(tonie, "name")),
                                    p(chapters(tonie).size() + " stories | " + duration(number(tonie, "remaining")) + " free")
                                            .withClass("body")),
                            action(p, "tonies/select-tonie", hidden("tonie", key),
                                    button(selected ? "Selected" : "Choose").withType("submit"))).withClass("row"),
                    p((int) number(tonie, "slots") + " chapter slots available").withClass("footnote"))
                    .withClass(selected ? "tonie selected" : "tonie");
            if (total > 0) tile.with(progress().withMax("100")
                    .withValue(Integer.toString((int) Math.max(0, Math.min(100, used * 100 / total))))
                    .attr("aria-label", "Tonie capacity used"));
            characters.with(tile);
        }
        var left = div(characters);
        if (p.destination() != null) left.with(chapterList(p));
        return div(left, div(storyPicker(p), review(p))).withClass("columns");
    }

    private DomContent storyPicker(StoryPage p) {
        var items = div();
        if (p.audioItems().isEmpty()) {
            items.with(p("No saved stories yet. Import an MP3 or bring one in from YouTube.")
                    .withClass("body"),
                    a("Open your library").withHref(url(p, "library")).withClass("button"));
        }
        for (Audio item : p.audioItems()) {
            boolean selected = p.audio() != null && item.id().equals(p.audio().id());
            items.with(div(div(h3(item.title()),
                                    p((item.creator().isEmpty() ? "" : item.creator() + " | ")
                                            + duration(item.duration())).withClass("body")),
                            action(p, "tonies/select-audio", hidden("audio", item.id()),
                                    button(selected ? "Selected" : "Choose").withType("submit")
                                            .withCondDisabled(selected)))
                    .withClass("story-row row"));
        }
        return div(h2("Choose a saved story"), items).withId("story-picker").withClass("card");
    }

    private DomContent chapterList(StoryPage p) {
        Map<String, Object> destination = p.destination();
        List<?> chapters = chapters(destination);
        var card = div(h2("On " + Values.text(destination, "name"))).withClass("card");
        if (chapters.isEmpty()) card.with(p("No chapters yet. Yours will be the first.").withClass("body"));
        for (int i = 0; i < chapters.size(); i++) {
            if (!(chapters.get(i) instanceof Map<?, ?> chapter)) continue;
            String chapterTitle = Objects.toString(chapter.get("title"), "");
            card.with(div(div(strong((i + 1) + ". " + chapterTitle),
                                    p(duration(number(chapter, "duration"))
                                            + (Boolean.TRUE.equals(chapter.get("transcoding")) ? " | Processing" : ""))
                                            .withClass("body")),
                            action(p, "tonies/delete-chapter", hidden("tonie", Values.text(destination, "key")),
                                    hidden("revision", Values.text(destination, "revision")), hidden("position", Integer.toString(i)),
                                    button("Delete chapter").withType("submit").withCondDisabled(p.busy()))
                                    .attr("onsubmit", "return confirm('Delete this chapter? Other chapters are kept.')"))
                    .withClass("story-row row"));
        }
        return card.with(label("Add a new story"),
                a("Choose another saved story").withHref("#story-picker").withClass("button primary"));
    }

    private DomContent review(StoryPage p) {
        var card = div(h2("Your next story"), p("Everything in one place before you upload.").withClass("body"))
                .withClass("card");
        if (p.destination() == null || p.audio() == null)
            return card.with(p(p.destination() == null ? "Choose a Creative Tonie for your selected story."
                    : "Choose a saved story from the library.").withClass("body"));
        Map<String, Object> destination = p.destination();
        String title = p.audio().title();
        double length = p.audio().duration();
        String source = "audio:" + p.audio().id();
        boolean fits = length <= number(destination, "remaining") && number(destination, "slots") > 0;
        var position = select().withName("position").withId("position");
        List<?> chapters = chapters(destination);
        for (int i = 0; i < chapters.size(); i++) {
            String name = chapters.get(i) instanceof Map<?, ?> chapter ? Objects.toString(chapter.get("title"), "") : "";
            position.with(option((i + 1) + ". Before " + name).withValue(Integer.toString(i)));
        }
        position.with(option((chapters.size() + 1) + ". At the end (append)")
                .withValue(Integer.toString(chapters.size())).isSelected());
        return card.with(h3(title), p(duration(length)).withClass("body"),
                label("Destination"), p(Values.text(destination, "name") + " | "
                        + duration(number(destination, "remaining")) + " available").withClass("body"),
                action(p, "tonies/upload", hidden("tonie", Values.text(destination, "key")), hidden("source", source),
                        hidden("selectionRevision", Long.toString(p.selectionRevision())),
                        hidden("revision", Values.text(destination, "revision")),
                        label("Chapter title").withFor("chapter-title"),
                        input().withId("chapter-title").withName("title").withValue(title).attr("maxlength", "200").isRequired(),
                        label("Insert new chapter").withFor("position"), position,
                        p(fits ? "Existing chapters are kept."
                                : "This story does not fit. Choose a Tonie with enough remaining time and chapter slots.")
                                .withClass(fits ? "review" : "notice"),
                        button("Upload saved MP3").withType("submit")
                                .withClass("primary").withCondDisabled(!fits || p.busy()))
                        .withId("review-form")
                        .attr("data-draft-source", source)
                        .attr("data-draft-tonie", Values.text(destination, "key"))
                        .attr("data-draft-revision", Values.text(destination, "revision"))
                        .attr("onsubmit", "return confirm('Upload this story to the selected Tonie?')"));
    }

    static InputTag hidden(String name, String value) {
        return input().withType("hidden").withName(name).withValue(value);
    }

    private static FormTag action(StoryPage page, String path, DomContent... content) {
        return form(hidden(page.csrf().getParameterName(), page.csrf().getToken()), each(content))
                .withMethod("post").withAction("/" + path);
    }

    private static DomContent linkTo(StoryPage p, String tab, String label) {
        boolean current = tab.equals(p.tab());
        boolean account = "tonies".equals(tab) && "account".equals(p.tab());
        var link = a(label).withHref(url(p, tab)).withClass(current || account ? "active" : "");
        if (current || account) link.attr("aria-current", current ? "page" : "location");
        return link;
    }

    private static String url(StoryPage page, String tab) {
        return StoryPageSupport.pageUrl(tab);
    }

    private static List<?> chapters(Map<String, Object> tonie) {
        return tonie.get("chapters") instanceof List<?> list ? list : List.of();
    }

    private static double number(Map<?, ?> item, String key) {
        return item.get(key) instanceof Number number ? number.doubleValue() : 0;
    }

    private static String duration(double seconds) {
        int value = (int) Math.max(0, seconds);
        return value >= 3600 ? String.format("%d:%02d:%02d", value / 3600, value / 60 % 60, value % 60)
                : String.format("%d:%02d", value / 60, value % 60);
    }
}
