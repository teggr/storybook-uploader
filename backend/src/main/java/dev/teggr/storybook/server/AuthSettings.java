package dev.teggr.storybook.server;

import java.net.URI;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
final class AuthSettings {
    final String domain;
    final String issuer;
    final String clientId;
    final String audience;
    final Set<String> allowedSubjects;

    AuthSettings(Environment env) {
        String domainValue = env.getProperty("AUTH0_DOMAIN", "").trim();
        String issuerValue = env.getProperty("AUTH0_ISSUER", "").trim();
        if (domainValue.isEmpty() && issuerValue.isEmpty())
            throw new IllegalStateException("AUTH0_DOMAIN or AUTH0_ISSUER is required.");
        String fromDomain = domainValue.isEmpty() ? null : normalizeIssuer(domainValue);
        String fromIssuer = issuerValue.isEmpty() ? null : normalizeIssuer(issuerValue);
        if (fromDomain != null && fromIssuer != null && !fromDomain.equals(fromIssuer))
            throw new IllegalStateException("AUTH0_DOMAIN and AUTH0_ISSUER must match.");
        issuer = fromIssuer != null ? fromIssuer : fromDomain;
        domain = URI.create(issuer).getHost();
        clientId = required(env, "AUTH0_CLIENT_ID");
        audience = required(env, "AUTH0_AUDIENCE");
        if (clientId.equals(audience))
            throw new IllegalStateException("AUTH0_AUDIENCE must differ from AUTH0_CLIENT_ID.");
        allowedSubjects = Arrays.stream(required(env, "AUTH0_ALLOWED_SUBJECTS").split(",", -1))
                .map(String::trim).filter(value -> !value.isEmpty()).collect(Collectors.toUnmodifiableSet());
        if (allowedSubjects.isEmpty()) throw new IllegalStateException("AUTH0_ALLOWED_SUBJECTS must not be empty.");
    }

    private static String required(Environment env, String name) {
        String value = env.getProperty(name, "").trim();
        if (value.isEmpty()) throw new IllegalStateException(name + " is required.");
        return value;
    }

    private static String normalizeIssuer(String value) {
        try {
            URI uri = URI.create(value.contains("://") ? value : "https://" + value);
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                    || uri.getPort() != -1 || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || !(uri.getRawPath().isEmpty() || uri.getRawPath().equals("/")))
                throw new IllegalArgumentException();
            return "https://" + uri.getHost().toLowerCase(java.util.Locale.ROOT) + "/";
        } catch (IllegalArgumentException error) {
            throw new IllegalStateException("Auth0 issuer must be an HTTPS domain.");
        }
    }
}
