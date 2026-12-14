package io.github.teggr.storybook.web.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class LoginController {
    @GetMapping("/login")
    public String login(CsrfToken csrf, HttpServletRequest request, Model model) {
        model.addAttribute("csrf", csrf);
        model.addAttribute("loginError", request.getParameterMap().containsKey("error"));
        model.addAttribute("loggedOut", request.getParameterMap().containsKey("logout"));
        return "login";
    }

    @GetMapping("/logout")
    public String logout(CsrfToken csrf, Model model) {
        model.addAttribute("csrf", csrf);
        return "logout";
    }
}
