package io.github.teggr.storybook.web;

import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class HomeController {
    @GetMapping("/")
    public String index(HttpSession session) {
        String flow = StorySession.create(session);
        return StoryPageSupport.redirect("library", flow);
    }
}
