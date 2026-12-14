package io.github.teggr.storybook.migrate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static io.github.teggr.storybook.migrate.TestJson.object;
import static io.github.teggr.storybook.migrate.TestJson.text;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest(properties = {"server.address=127.0.0.1", "server.port=8080"})
@AutoConfigureMockMvc
@DirtiesContext
class SecurityIntegrationTest {
    private static final Path root = createTempDirectory();
    @Autowired MockMvc mvc;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("storybook.data", () -> root.resolve("data").toString());
    }

    @Test
    void loginProtectsOperationalRoutesAndKeepsRequiredPublicRoutesAvailable() throws Exception {
        MockHttpServletResponse page = mvc.perform(get("/").header("Host", "localhost:8080"))
                .andReturn().getResponse();
        assertEquals(302, page.getStatus());
        assertEquals("/login", page.getRedirectedUrl());

        MockHttpServletResponse api = mvc.perform(get("/api/config").header("Host", "localhost:8080"))
                .andReturn().getResponse();
        assertEquals(401, api.getStatus());
        assertTrue(api.getHeader("Cache-Control").contains("no-store"));
        assertEquals(401, mvc.perform(get("/api/audio/example.js")).andReturn().getResponse().getStatus());
        assertEquals(302, mvc.perform(get("/").header("Host", "storybook.example"))
                .andReturn().getResponse().getStatus());
        assertEquals(401, mvc.perform(get("/api/config").header("Host", "storybook.example")
                .header("Origin", "https://storybook.example"))
                .andReturn().getResponse().getStatus());
        MockHttpServletResponse login = mvc.perform(get("/login").header("Host", "localhost:8080"))
                .andReturn().getResponse();
        assertEquals(200, login.getStatus());
        assertTrue(login.getContentAsString().startsWith("<!DOCTYPE html>"));
        assertTrue(login.getContentAsString().contains("name=\"_csrf\""));
        assertTrue(login.getContentAsString().contains("action=\"/login\""));
        assertTrue(login.getContentAsString().contains("name=\"remember-me\""));
        assertTrue(mvc.perform(get("/login?error")).andReturn().getResponse()
                .getContentAsString().contains("Invalid username or password."));
        assertTrue(mvc.perform(get("/login?logout")).andReturn().getResponse()
                .getContentAsString().contains("You have signed out."));
        MockHttpServletResponse css = mvc.perform(get("/assets/app.css").header("Host", "localhost:8080"))
                .andReturn().getResponse();
        assertEquals(200, css.getStatus());
        assertTrue(css.getContentAsString().contains(".login"));
        assertEquals(200, mvc.perform(get("/actuator/health").header("Host", "localhost:8080"))
                .andReturn().getResponse().getStatus());
    }

    @Test
    void formLoginRememberMeAndLogoutManageTheSession() throws Exception {
        var result = mvc.perform(post("/login").header("Host", "localhost:8080")
                .param("username", "articulate").param("password", "change-me")
                .param("remember-me", "on").with(csrf())).andReturn();
        assertEquals(302, result.getResponse().getStatus());
        assertEquals("/", result.getResponse().getRedirectedUrl());
        assertNotNull(result.getResponse().getCookie("remember-me"));
        assertEquals(200, mvc.perform(get("/api/config")
                .cookie(result.getResponse().getCookie("remember-me")))
                .andReturn().getResponse().getStatus());
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertNotNull(session);
        var config = mvc.perform(get("/api/config").header("Host", "localhost:8080").session(session))
                .andReturn().getResponse();
        assertEquals(200, config.getStatus());
        String csrfToken = text(object(config.getContentAsString()), "token");
        assertFalse(csrfToken.isBlank());
        assertEquals(403, mvc.perform(post("/api/credentials").session(session)
                .contentType("application/json").content("{\"username\":\"test\",\"password\":\"secret\"}"))
                .andReturn().getResponse().getStatus());
        assertEquals(403, mvc.perform(post("/api/credentials").session(session)
                .header("X-CSRF-TOKEN", "invalid").contentType("application/json")
                .content("{\"username\":\"test\",\"password\":\"secret\"}"))
                .andReturn().getResponse().getStatus());
        var otherLogin = mvc.perform(post("/login")
                .param("username", "articulate").param("password", "change-me").with(csrf())).andReturn();
        MockHttpSession otherSession = (MockHttpSession) otherLogin.getRequest().getSession(false);
        assertNotNull(otherSession);
        assertEquals(403, mvc.perform(post("/api/credentials").session(otherSession)
                .header("X-CSRF-TOKEN", csrfToken).contentType("application/json")
                .content("{\"username\":\"test\",\"password\":\"secret\"}"))
                .andReturn().getResponse().getStatus());
        assertEquals(200, mvc.perform(post("/api/credentials").session(session)
                .header("X-CSRF-TOKEN", csrfToken).contentType("application/json")
                .content("{\"username\":\"test\",\"password\":\"secret\"}"))
                .andReturn().getResponse().getStatus());

        MockHttpServletResponse logoutPage = mvc.perform(get("/logout").header("Host", "localhost:8080")
                .session(session)).andReturn().getResponse();
        assertEquals(200, logoutPage.getStatus());
        assertTrue(logoutPage.getContentAsString().contains("name=\"_csrf\""));

        MockHttpServletResponse logout = mvc.perform(post("/logout").header("Host", "localhost:8080")
                .session(session).with(csrf())).andReturn().getResponse();
        assertEquals(302, logout.getStatus());
        assertEquals("/login?logout", logout.getRedirectedUrl());
        assertEquals(0, logout.getCookie("remember-me").getMaxAge());
        MockHttpServletResponse signedOut = mvc.perform(get(logout.getRedirectedUrl()))
                .andReturn().getResponse();
        assertEquals(200, signedOut.getStatus());
        assertTrue(signedOut.getContentAsString().contains("name=\"_csrf\""));
        assertEquals(401, mvc.perform(get("/api/config").header("Host", "localhost:8080"))
                .andReturn().getResponse().getStatus());
    }

    @Test
    void cachedClientsCanUseTheLegacyCsrfHeaderWithoutBypassingSessionValidation() throws Exception {
        var login = mvc.perform(post("/login")
                .param("username", "articulate").param("password", "change-me").with(csrf())).andReturn();
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        assertNotNull(session);
        var config = mvc.perform(get("/api/config").session(session)).andReturn().getResponse();
        String token = text(object(config.getContentAsString()), "token");
        assertFalse(token.isBlank());

        assertEquals(400, mvc.perform(post("/api/credentials").session(session)
                .header("X-Storybook-Token", token).contentType("application/json").content("{}"))
                .andReturn().getResponse().getStatus());
        assertEquals(403, mvc.perform(post("/api/credentials").session(session)
                .header("X-Storybook-Token", "invalid").contentType("application/json").content("{}"))
                .andReturn().getResponse().getStatus());
        assertEquals(403, mvc.perform(post("/api/credentials").session(session)
                .header("X-Storybook-Token", token).header("X-CSRF-TOKEN", "invalid")
                .contentType("application/json").content("{}"))
                .andReturn().getResponse().getStatus());

        var otherLogin = mvc.perform(post("/login")
                .param("username", "articulate").param("password", "change-me").with(csrf())).andReturn();
        MockHttpSession otherSession = (MockHttpSession) otherLogin.getRequest().getSession(false);
        assertNotNull(otherSession);
        assertEquals(403, mvc.perform(post("/api/credentials").session(otherSession)
                .header("X-Storybook-Token", token).contentType("application/json").content("{}"))
                .andReturn().getResponse().getStatus());
        assertEquals(403, mvc.perform(post("/logout").session(session)
                .header("X-Storybook-Token", token)).andReturn().getResponse().getStatus());
        assertEquals(200, mvc.perform(post("/api/credentials").session(session)
                .header("X-Storybook-Token", token).contentType("application/json")
                .content("{\"username\":\"test\",\"password\":\"secret\"}"))
                .andReturn().getResponse().getStatus());
    }

    private static Path createTempDirectory() {
        try {
            return Files.createTempDirectory("storybook-security-test-");
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }
}
