package io.github.teggr.storybook.web.security;

import io.github.teggr.j2html.toolkit.templates.HtmlComponent;
import io.github.teggr.j2html.toolkit.templates.HtmlTemplate;
import io.github.teggr.j2html.toolkit.templates.RenderContext;
import j2html.tags.DomContent;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Component;

import static j2html.TagCreator.*;

@Component
@HtmlTemplate("login")
public class LoginComponent implements HtmlComponent {
    @Override
    public DomContent render(RenderContext context) {
        CsrfToken csrf = context.require("csrf", CsrfToken.class);
        boolean error = context.require("loginError", Boolean.class);
        boolean loggedOut = context.require("loggedOut", Boolean.class);
        return each(document(), html(
                head(
                        meta().withCharset("utf-8"),
                        meta().withName("viewport").withContent("width=device-width, initial-scale=1, viewport-fit=cover"),
                        meta().withName("theme-color").withContent("#d6001c"),
                        meta().withName("apple-mobile-web-app-capable").withContent("yes"),
                        meta().withName("apple-mobile-web-app-title").withContent("Storybook"),
                        title("Sign in - storybook"),
                        link().withRel("manifest").withHref("/assets/manifest.webmanifest"),
                        link().withRel("apple-touch-icon").withHref("/assets/apple-touch-icon.png"),
                        link().withRel("stylesheet").withHref("/assets/app.css")),
                body(
                        header(a("storybook").withClass("brand").withHref("/")),
                        main(
                                div(
                                        h1("Welcome to storybook"),
                                        p("Sign in to your audio library.").withClass("subtitle"),
                                        div(
                                                h2("Sign in"),
                                                iff(error, p("Invalid username or password.").withClass("notice").attr("role", "alert")),
                                                iff(loggedOut, p("You have signed out.").withClass("body").attr("role", "status")),
                                                form(
                                                        input().withType("hidden").withName(csrf.getParameterName()).withValue(csrf.getToken()),
                                                        label("Username").withFor("username"),
                                                        input().withId("username").withName("username").withType("text")
                                                                .attr("autocomplete", "username").isRequired(),
                                                        label("Password").withFor("password"),
                                                        input().withId("password").withName("password").withType("password")
                                                                .attr("autocomplete", "current-password").isRequired(),
                                                        label(input().withType("checkbox").withName("remember-me"),
                                                                text("Remember me")).withClass("checkbox"),
                                                        button("Sign in").withType("submit").withClass("primary"))
                                                        .withMethod("post").withAction("/login"))
                                                .withClass("card"))
                                        .withClass("login"))).withLang("en")));
    }
}
