package dev.teggr.storybook.server;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Test-only Auth0 replacement, loaded exclusively by FixtureServer. */
@RestController
final class BrowserFixtureAuth {
    @GetMapping(value = "/auth0-spa-js.production.js", produces = "application/javascript")
    ResponseEntity<String> sdk() {
        return ResponseEntity.ok().header("Cache-Control", "no-store").body("""
                window.auth0 = {Auth0Client: class {
                  async checkSession() {}
                  async isAuthenticated() { return sessionStorage.getItem("storybook-fixture-auth") === "yes"; }
                  async loginWithRedirect(options) {
                    sessionStorage.setItem("storybook-fixture-auth", "yes");
                    window.location.assign(options.appState.returnTo);
                  }
                  async logout(options) {
                    sessionStorage.removeItem("storybook-fixture-auth");
                    if (options.openUrl !== false) window.location.assign(options.logoutParams.returnTo);
                  }
                  async getTokenSilently() {
                    if (!await this.isAuthenticated()) throw new Error("login_required");
                    const response = await fetch("/fixture-token", {cache: "no-store"});
                    if (!response.ok) throw new Error("fixture token unavailable");
                    return response.text();
                  }
                }};
                """);
    }

    @GetMapping(value = "/fixture-token", produces = MediaType.TEXT_PLAIN_VALUE)
    ResponseEntity<String> token() {
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(TestAuth.token());
    }
}
