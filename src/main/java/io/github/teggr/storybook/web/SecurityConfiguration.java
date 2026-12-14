package io.github.teggr.storybook.web;

import java.util.UUID;
import java.util.function.Supplier;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestHandler;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.security.web.util.matcher.RequestHeaderRequestMatcher;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.http.HttpStatus;

@Configuration
public class SecurityConfiguration {
    private static final int REMEMBER_ME_VALIDITY_SECONDS = 30 * 24 * 60 * 60;

    @Bean
    public SecurityFilterChain security(HttpSecurity http, RequestBodies bodies,
            UserDetailsService userDetailsService,
            @Value("${storybook.security.remember-me.key:}") String configuredRememberMeKey) throws Exception {
        HttpSessionRequestCache requestCache = new HttpSessionRequestCache();
        requestCache.setMatchingRequestParameterName(null);
        requestCache.setRequestMatcher(new AndRequestMatcher(
                new NegatedRequestMatcher(PathPatternRequestMatcher.withDefaults().matcher("/api/**")),
                new NegatedRequestMatcher(new RequestHeaderRequestMatcher("HX-Request", "true"))));
        String rememberMeKey = configuredRememberMeKey == null || configuredRememberMeKey.isBlank()
                ? UUID.randomUUID().toString() : configuredRememberMeKey;
        http.authorizeHttpRequests(auth -> auth
                .requestMatchers("/api/**", "/stories/media/**").authenticated()
                .requestMatchers(HttpMethod.GET, "/login", "/favicon.ico", "/app.css", "/**/*.css", "/**/*.js",
                        "/**/*.png", "/**/*.jpg", "/**/*.jpeg", "/**/*.svg", "/**/*.ico", "/**/*.gif",
                        "/**/*.webp", "/**/*.woff", "/**/*.woff2", "/**/*.ttf", "/**/*.eot", "/**/*.res",
                        "/manifest.json", "/assets/manifest.webmanifest", "/cn1-version-numbers",
                        "/actuator/health").permitAll()
                .anyRequest().authenticated());
        http.requestCache(cache -> cache.requestCache(requestCache));
        http.csrf(csrf -> csrf.csrfTokenRequestHandler(new LegacyCsrfHeaderHandler()));
        http.formLogin(login -> login.loginPage("/login").defaultSuccessUrl("/").permitAll());
        http.rememberMe(rememberMe -> rememberMe.key(rememberMeKey)
                .tokenValiditySeconds(REMEMBER_ME_VALIDITY_SECONDS).userDetailsService(userDetailsService));
        http.exceptionHandling(exceptions -> exceptions
                .defaultAuthenticationEntryPointFor(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                        PathPatternRequestMatcher.withDefaults().matcher("/api/**"))
                .defaultAuthenticationEntryPointFor((request, response, error) -> {
                    response.setStatus(HttpStatus.UNAUTHORIZED.value());
                    response.setHeader("HX-Redirect", request.getContextPath() + "/login");
                }, new RequestHeaderRequestMatcher("HX-Request", "true"))
                .defaultAuthenticationEntryPointFor(new LoginUrlAuthenticationEntryPoint("/login"),
                        AnyRequestMatcher.INSTANCE));
        http.httpBasic(basic -> basic.disable());
        http.headers(headers -> headers.frameOptions(frame -> frame.deny()).referrerPolicy(referrer ->
                        referrer.policy(org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.SAME_ORIGIN)));
        http.addFilterAfter(bodies, AuthorizationFilter.class);
        return http.build();
    }

    private static final class LegacyCsrfHeaderHandler implements CsrfTokenRequestHandler {
        private final XorCsrfTokenRequestAttributeHandler delegate = new XorCsrfTokenRequestAttributeHandler();
        private final PathPatternRequestMatcher api = PathPatternRequestMatcher.withDefaults().matcher("/api/**");

        @Override
        public void handle(HttpServletRequest request, HttpServletResponse response, Supplier<CsrfToken> token) {
            delegate.handle(request, response, token);
        }

        @Override
        public String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken token) {
            String legacy = request.getHeader("X-Storybook-Token");
            if (!api.matches(request) || legacy == null
                    || request.getHeader(token.getHeaderName()) != null) {
                return delegate.resolveCsrfTokenValue(request, token);
            }
            // Older cached browser bundles send the same session token under their previous header name.
            return delegate.resolveCsrfTokenValue(new HttpServletRequestWrapper(request) {
                @Override public String getHeader(String name) {
                    return token.getHeaderName().equalsIgnoreCase(name) ? legacy : super.getHeader(name);
                }
            }, token);
        }
    }

    @Bean
    public FilterRegistrationBean<RequestBodies> bodiesRegistration(RequestBodies filter) {
        var registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }
}
