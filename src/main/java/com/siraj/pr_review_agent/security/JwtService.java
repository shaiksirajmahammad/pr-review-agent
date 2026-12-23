package com.siraj.pr_review_agent.security;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

/**
 * Issues and checks the app's own JWTs. After "Sign in with GitHub", the user gets a JWT
 * (signed with HMAC-SHA256 using {@code APP_JWT_SECRET}) in an HttpOnly cookie. Every request
 * carries it, so the server keeps no session: it only verifies the signature and expiry.
 */
@Component
public class JwtService {

    public static final String COOKIE = "pr_review_token";
    static final String ISSUER = "pr-review-agent";
    static final Duration LIFETIME = Duration.ofHours(8);
    private static final int MIN_SECRET_BYTES = 32;   // HS256 needs a 256-bit key

    private static final Logger log = LoggerFactory.getLogger(JwtService.class);

    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final Clock clock;

    @Autowired
    public JwtService(@Value("${security.jwt-secret:}") String secret) {
        this(secret, Clock.systemUTC());
    }

    JwtService(String secret, Clock clock) {
        SecretKey key = new SecretKeySpec(secretBytes(secret), "HmacSHA256");
        this.encoder = NimbusJwtEncoder.withSecretKey(key).algorithm(MacAlgorithm.HS256).build();
        NimbusJwtDecoder nimbusDecoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        nimbusDecoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));   // checks exp, nbf, iss
        this.decoder = nimbusDecoder;
        this.clock = clock;
    }

    private static byte[] secretBytes(String secret) {
        if (secret == null || secret.isBlank()) {
            log.warn("APP_JWT_SECRET is not set: using a random key, so everyone is signed out when the app restarts");
            byte[] random = new byte[MIN_SECRET_BYTES];
            new SecureRandom().nextBytes(random);
            return random;
        }
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("APP_JWT_SECRET must be at least " + MIN_SECRET_BYTES + " characters");
        }
        return bytes;
    }

    public String issue(String login, String name, String avatarUrl, List<String> roles) {
        Instant now = clock.instant();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject(login)
                .issuedAt(now)
                .expiresAt(now.plus(LIFETIME))
                .claim("roles", roles);
        if (name != null) {
            claims.claim("name", name);
        }
        if (avatarUrl != null) {
            claims.claim("avatar", avatarUrl);
        }
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }

    public JwtDecoder decoder() {
        return decoder;
    }

    /**
     * HttpOnly: page scripts can't read it, so an XSS bug can't steal it.
     * SameSite=Strict: other sites can't make the browser send it (CSRF protection).
     * Secure: only over HTTPS (when the request came in over HTTPS).
     */
    public ResponseCookie cookie(String token, boolean secure) {
        return ResponseCookie.from(COOKIE, token)
                .httpOnly(true).secure(secure).sameSite("Strict").path("/")
                .maxAge(LIFETIME).build();
    }

    public ResponseCookie clearedCookie(boolean secure) {
        return ResponseCookie.from(COOKIE, "")
                .httpOnly(true).secure(secure).sameSite("Strict").path("/")
                .maxAge(0).build();
    }
}
