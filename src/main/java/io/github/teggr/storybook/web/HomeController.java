package io.github.teggr.storybook.web;

import io.github.teggr.storybook.flows.StoryFlow;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class HomeController {
    @GetMapping("/")
    public String index(HttpSession session) {
        StoryFlow flow = StoryFlow.create(session);
        return StoryPageSupport.redirect("library", flow);
    }
}
