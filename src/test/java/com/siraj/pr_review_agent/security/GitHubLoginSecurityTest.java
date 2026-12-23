package com.siraj.pr_review_agent.security;

import java.util.List;

import jakarta.servlet.http.Cookie;

import com.siraj.pr_review_agent.review.ReviewOutcome;
import com.siraj.pr_review_agent.review.ReviewService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Security with "Sign in with GitHub" turned on: everything needs a valid JWT and the right role. */
@SpringBootTest(properties = {
        "security.github-oauth.client-id=test-client",
        "security.github-oauth.client-secret=test-client-secret",
        "security.admins=alice",
        "security.viewers=bob"})
class GitHubLoginSecurityTest {

    @Autowired
    WebApplicationContext context;
    @Autowired
    JwtService jwtService;
    @MockitoBean
    ReviewService reviewService;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(reviewService.review(anyString(), anyString(), anyInt(), anyBoolean()))
                .thenReturn(new ReviewOutcome("a".repeat(40), true, false, "ok", List.of(), List.of(),
                        new ReviewOutcome.Stats(1, 0, 1, 10, 5)));
    }

    private Cookie cookieFor(String login, String... roles) {
        return new Cookie(JwtService.COOKIE, jwtService.issue(login, null, null, List.of(roles)));
    }

    @Test
    void apiNeedsSignInEvenFromThisMachine() throws Exception {
        mvc.perform(get("/reviews/history")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me")).andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false))
                .andExpect(jsonPath("$.loginUrl").value("/oauth2/authorization/github"));
    }

    @Test
    void signInRedirectsToGitHub() throws Exception {
        mvc.perform(get("/oauth2/authorization/github"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", startsWith("https://github.com/login/oauth/authorize")));
    }

    @Test
    void viewerCanPreviewAndBrowseButNotPost() throws Exception {
        Cookie bob = cookieFor("bob", "VIEWER");

        mvc.perform(get("/api/me").cookie(bob))
                .andExpect(jsonPath("$.login").value("bob"))
                .andExpect(jsonPath("$.roles[0]").value("VIEWER"));
        mvc.perform(get("/reviews/history").cookie(bob)).andExpect(status().isOk());
        mvc.perform(post("/review-agent").cookie(bob).param("owner", "o").param("repo", "r")
                .param("pr", "1").param("post", "false")).andExpect(status().isOk());
        mvc.perform(post("/review-agent").cookie(bob).param("owner", "o").param("repo", "r")
                        .param("pr", "1").param("post", "true"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(startsWith("Only admins")));
    }

    @Test
    void adminCanPostAndBearerHeaderWorksToo() throws Exception {
        String token = jwtService.issue("alice", null, null, List.of("ADMIN", "VIEWER"));

        mvc.perform(post("/review-agent").header("Authorization", "Bearer " + token)
                .param("owner", "o").param("repo", "r").param("pr", "1").param("post", "true"))
                .andExpect(status().isOk());
    }

    @Test
    void tamperedTokenIsRejectedButPublicPagesStillLoad() throws Exception {
        Cookie forged = new Cookie(JwtService.COOKIE, cookieFor("bob", "VIEWER").getValue() + "x");

        mvc.perform(get("/reviews/history").cookie(forged)).andExpect(status().isUnauthorized());
        mvc.perform(get("/").cookie(forged)).andExpect(status().isOk());
        mvc.perform(post("/auth/logout").cookie(forged)).andExpect(status().isNoContent())
                .andExpect(header().string("Set-Cookie", startsWith(JwtService.COOKIE + "=;")));
    }

    @Test
    void webhookStaysOpenBecauseItIsCheckedByItsSignature() throws Exception {
        mvc.perform(post("/webhook/github").header("X-GitHub-Event", "ping")
                        .contentType("application/json").content("{}"))
                .andExpect(status().isOk());
    }
}
