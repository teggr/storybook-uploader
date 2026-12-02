package dev.teggr.storybook.server;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

final class TestAuth {
    static final String ISSUER = "https://tenant.example/";
    static final String SUBJECT = "auth0|allowed";
    static final Map<String, Object> PROPERTIES = Map.of(
            "AUTH0_DOMAIN", "tenant.example", "AUTH0_CLIENT_ID", "client-id",
            "AUTH0_AUDIENCE", "https://api.example/", "AUTH0_ALLOWED_SUBJECTS", SUBJECT);
    static final KeyPair KEY = key();

    static KeyPair key() {
        try {
            var generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception error) { throw new IllegalStateException(error); }
    }

    static JWTClaimsSet.Builder claims() {
        return new JWTClaimsSet.Builder().issuer(ISSUER).subject(SUBJECT)
                .audience(List.of("https://api.example/"))
                .issueTime(Date.from(Instant.now()))
                .expirationTime(Date.from(Instant.now().plusSeconds(300)));
    }

    static String token() { return sign(claims().build(), KEY); }

    static String hmacToken() {
        try {
            var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims().build());
            jwt.sign(new com.nimbusds.jose.crypto.MACSigner(new byte[32]));
            return jwt.serialize();
        } catch (Exception error) { throw new IllegalStateException(error); }
    }

    static String sign(JWTClaimsSet claims, KeyPair key) {
        try {
            var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
            jwt.sign(new RSASSASigner((RSAPrivateKey) key.getPrivate()));
            return jwt.serialize();
        } catch (Exception error) { throw new IllegalStateException(error); }
    }

    @TestConfiguration
    static class Configuration {
        @Bean @Primary
        JwtDecoder testJwtDecoder(AuthSettings settings) {
            var decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) KEY.getPublic()).build();
            decoder.setJwtValidator(SecurityConfiguration.validators(settings));
            return decoder;
        }
    }
}
