package com.siraj.pr_review_agent.github;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class GitHubAppAuthTest {

    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    private MockRestServiceServer server;
    private MutableClock clock;
    private GitHubAppAuth auth;

    /** A clock the test can move forward. */
    static class MutableClock extends Clock {
        Instant now = NOW;
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @BeforeEach
    void setUp() throws Exception {
        if (AppJwtTest.keys == null) {
            AppJwtTest.generateKeys();
        }
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        clock = new MutableClock();
        auth = new GitHubAppAuth("123", AppJwtTest.keys.getPrivate(), builder, clock);
    }

    private void expectTokenCreation(String token, Instant expiresAt) {
        server.expect(once(), requestTo("https://api.github.com/app/installations/42/access_tokens"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", org.hamcrest.Matchers.startsWith("Bearer ey")))
                .andRespond(withSuccess("{\"token\":\"" + token + "\",\"expires_at\":\"" + expiresAt + "\"}",
                        MediaType.APPLICATION_JSON));
    }

    @Test
    void findsTheInstallationThenCachesItsToken() {
        server.expect(once(), requestTo("https://api.github.com/repos/octo/demo/installation"))
                .andExpect(header("Authorization", org.hamcrest.Matchers.startsWith("Bearer ey")))
                .andRespond(withSuccess("{\"id\":42,\"account\":{\"login\":\"octo\"}}", MediaType.APPLICATION_JSON));
        expectTokenCreation("ghs_first", NOW.plusSeconds(3600));

        assertEquals("ghs_first", auth.tokenFor("octo", "demo"));
        assertEquals("ghs_first", auth.tokenFor("Octo", "Demo"));   // cached; names are case-insensitive
        server.verify();
    }

    @Test
    void renewsTheTokenShortlyBeforeItExpires() {
        auth.rememberInstallation("octo", "demo", 42);   // as a webhook would
        expectTokenCreation("ghs_first", NOW.plusSeconds(3600));
        expectTokenCreation("ghs_second", NOW.plusSeconds(7200));

        assertEquals("ghs_first", auth.tokenFor("octo", "demo"));
        clock.now = NOW.plusSeconds(3600 - 4 * 60);              // within 5 minutes of expiry
        assertEquals("ghs_second", auth.tokenFor("octo", "demo"));
        server.verify();
    }

    @Test
    void clearErrorWhenTheAppIsNotInstalled() {
        server.expect(requestTo("https://api.github.com/repos/octo/other/installation"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        BadRequestException e = assertThrows(BadRequestException.class, () -> auth.tokenFor("octo", "other"));
        assertEquals(true, e.getMessage().contains("not installed on octo/other"));
    }
}
