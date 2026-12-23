package com.siraj.pr_review_agent.security;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GitHubLoginSuccessHandlerTest {

    private final JwtService jwt = new JwtService(JwtServiceTest.SECRET);
    private final GitHubLoginSuccessHandler handler =
            new GitHubLoginSuccessHandler(jwt, new UserRoles("alice", "bob"));

    private static OAuth2AuthenticationToken githubUser(String login) {
        DefaultOAuth2User user = new DefaultOAuth2User(List.of(new SimpleGrantedAuthority("OAUTH2_USER")),
                Map.of("login", login, "name", login.toUpperCase(), "avatar_url", "https://avatars/" + login), "login");
        return new OAuth2AuthenticationToken(user, user.getAuthorities(), "github");
    }

    @Test
    void allowedUserGetsAJwtCookieAndTheLoginSessionIsDropped() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.getSession(true);
        MockHttpServletResponse response = new MockHttpServletResponse();

        handler.onAuthenticationSuccess(request, response, githubUser("alice"));

        assertEquals("/", response.getRedirectedUrl());
        String setCookie = response.getHeader("Set-Cookie");
        assertTrue(setCookie.startsWith(JwtService.COOKIE + "="));
        String token = setCookie.substring(JwtService.COOKIE.length() + 1, setCookie.indexOf(';'));
        assertEquals(List.of("ADMIN", "VIEWER"), jwt.decoder().decode(token).getClaimAsStringList("roles"));
        assertNull(request.getSession(false), "the temporary login session must be gone");
    }

    @Test
    void userWithoutARoleIsSentBackWithoutAToken() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        handler.onAuthenticationSuccess(new MockHttpServletRequest(), response, githubUser("mallory"));

        assertEquals("/?login=denied&user=mallory", response.getRedirectedUrl());
        assertNull(response.getHeader("Set-Cookie"));
    }

    @Test
    void rolesFollowTheConfiguredLists() {
        UserRoles roles = new UserRoles("Alice", "bob,carol");
        assertEquals(List.of("ADMIN", "VIEWER"), roles.rolesFor("alice"));
        assertEquals(List.of("VIEWER"), roles.rolesFor("CAROL"));
        assertEquals(List.of(), roles.rolesFor("dave"));
        assertEquals(List.of("VIEWER"), new UserRoles("", "*").rolesFor("anyone"));
    }
}
