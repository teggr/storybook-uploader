package io.github.teggr.storybook.web.security;

import io.github.teggr.j2html.toolkit.templates.HtmlComponent;
import io.github.teggr.j2html.toolkit.templates.HtmlTemplate;
import io.github.teggr.j2html.toolkit.templates.RenderContext;
import j2html.tags.DomContent;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Component;

import static j2html.TagCreator.*;

@Component
@HtmlTemplate("logout")
public class LogoutComponent implements HtmlComponent {
    @Override
    public DomContent render(RenderContext context) {
        CsrfToken csrf = context.require("csrf", CsrfToken.class);
        return each(document(), html(
                head(meta().withCharset("utf-8"),
                        meta().withName("viewport").withContent("width=device-width, initial-scale=1, viewport-fit=cover"),
                        title("Sign out - storybook"), link().withRel("stylesheet").withHref("/assets/app.css")),
                body(header(a("storybook").withClass("brand").withHref("/")),
                        main(div(h1("Sign out?"),
                                div(form(
                                        input().withType("hidden").withName(csrf.getParameterName()).withValue(csrf.getToken()),
                                        button("Sign out").withType("submit").withClass("primary"),
                                        a("Cancel").withHref("/").withClass("button"))
                                        .withMethod("post").withAction("/logout")).withClass("card"))
                                .withClass("login"))).withLang("en")));
    }
}
