package com.siraj.pr_review_agent.security;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseCookie;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtServiceTest {

    static final String SECRET = "test-secret-test-secret-test-secret-0123456789";

    @Test
    void issuedTokenDecodesWithItsClaims() {
        JwtService service = new JwtService(SECRET);

        String token = service.issue("alice", "Alice A", "https://avatars/alice", List.of("ADMIN", "VIEWER"));
        Jwt jwt = service.decoder().decode(token);

        assertEquals("alice", jwt.getSubject());
        assertEquals("pr-review-agent", jwt.getClaimAsString("iss"));
        assertEquals(List.of("ADMIN", "VIEWER"), jwt.getClaimAsStringList("roles"));
        assertEquals("Alice A", jwt.getClaimAsString("name"));
        assertEquals(JwtService.LIFETIME, java.time.Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt()));
    }

    @Test
    void tokenSignedWithAnotherSecretIsRejected() {
        String token = new JwtService("another-secret-another-secret-another-123").issue("eve", null, null, List.of("ADMIN"));

        assertThrows(JwtException.class, () -> new JwtService(SECRET).decoder().decode(token));
    }

    @Test
    void expiredTokenIsRejected() {
        Clock nineHoursAgo = Clock.fixed(Instant.now().minusSeconds(9 * 3600), ZoneOffset.UTC);
        String token = new JwtService(SECRET, nineHoursAgo).issue("alice", null, null, List.of("ADMIN"));

        assertThrows(JwtException.class, () -> new JwtService(SECRET).decoder().decode(token));
    }

    @Test
    void shortSecretIsRefused() {
        assertThrows(IllegalStateException.class, () -> new JwtService("too-short"));
    }

    @Test
    void cookieIsHttpOnlyStrictAndExpiresWithTheToken() {
        ResponseCookie cookie = new JwtService(SECRET).cookie("abc", true);
        String header = cookie.toString();

        assertTrue(header.contains("HttpOnly"));
        assertTrue(header.contains("Secure"));
        assertTrue(header.contains("SameSite=Strict"));
        assertEquals(JwtService.LIFETIME, cookie.getMaxAge());
    }
}
