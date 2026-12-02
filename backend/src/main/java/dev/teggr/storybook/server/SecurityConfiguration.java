package dev.teggr.storybook.server;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.web.header.HeaderWriterFilter;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.http.HttpMethod;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import java.time.Duration;
import java.util.List;

@Configuration
public class SecurityConfiguration {
    @Bean
    public SecurityFilterChain security(HttpSecurity http, LocalSecurity local, RequestBodies bodies, AuthSettings settings) throws Exception {
        http.csrf(csrf -> csrf.disable());
        http.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
        http.authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.GET, "/api/auth/config").permitAll()
                .requestMatchers("/api", "/api/**").access((authentication, context) -> {
                    var authn = authentication.get();
                    boolean allowed = authn instanceof JwtAuthenticationToken jwt
                            && settings.allowedSubjects.contains(jwt.getToken().getSubject());
                    return new org.springframework.security.authorization.AuthorizationDecision(allowed);
                })
                .anyRequest().permitAll());
        http.oauth2ResourceServer(resource -> resource.jwt(jwt -> jwt.jwtAuthenticationConverter(token ->
                        new JwtAuthenticationToken(token, List.of(), token.getIssuer() + "|" + token.getSubject())))
                .authenticationEntryPoint((request, response, error) ->
                        LocalSecurity.writeProblem(response, new Problem(401, "Authentication required.")))
                .accessDeniedHandler((request, response, error) ->
                        LocalSecurity.writeProblem(response, new Problem(403, "Access denied."))));
        http.exceptionHandling(errors -> errors.authenticationEntryPoint((request, response, error) ->
                        LocalSecurity.writeProblem(response, new Problem(401, "Authentication required.")))
                .accessDeniedHandler((request, response, error) ->
                        LocalSecurity.writeProblem(response, new Problem(403, "Access denied."))));
        http.httpBasic(basic -> basic.disable());
        http.formLogin(login -> login.disable());
        http.logout(logout -> logout.disable());
        http.requestCache(cache -> cache.disable());
        http.headers(headers -> headers.cacheControl(cache -> cache.disable())
                .frameOptions(frame -> frame.deny()).referrerPolicy(referrer ->
                        referrer.policy(org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.SAME_ORIGIN)));
        http.addFilterBefore(local, HeaderWriterFilter.class);
        http.addFilterAfter(bodies, AuthorizationFilter.class);
        return http.build();
    }

    @Bean
    public JwtDecoder jwtDecoder(AuthSettings settings) {
        var decoder = NimbusJwtDecoder.withJwkSetUri(settings.issuer + ".well-known/jwks.json")
                .jwsAlgorithm(SignatureAlgorithm.RS256).build();
        decoder.setJwtValidator(validators(settings));
        return decoder;
    }

    static OAuth2TokenValidator<Jwt> validators(AuthSettings settings) {
        var timestamps = new JwtTimestampValidator(Duration.ZERO);
        OAuth2TokenValidator<Jwt> claims = jwt -> {
            if (jwt.getExpiresAt() == null || jwt.getSubject() == null || jwt.getSubject().isBlank()
                    || jwt.getAudience() == null || !jwt.getAudience().contains(settings.audience)
                    || jwt.getAudience().contains(settings.clientId))
                return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
            return OAuth2TokenValidatorResult.success();
        };
        return new DelegatingOAuth2TokenValidator<>(timestamps, new JwtIssuerValidator(settings.issuer), claims);
    }

    @Bean
    public FilterRegistrationBean<LocalSecurity> localRegistration(LocalSecurity filter) {
        var registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<RequestBodies> bodiesRegistration(RequestBodies filter) {
        var registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }
}
