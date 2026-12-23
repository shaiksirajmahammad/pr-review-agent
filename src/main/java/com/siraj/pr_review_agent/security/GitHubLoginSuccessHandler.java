package com.siraj.pr_review_agent.security;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;

/**
 * Runs after GitHub confirms who the user is. If the user has a role, it issues the app's
 * JWT in a cookie; either way it drops the temporary login session, since everything after
 * this point is authenticated by the JWT alone.
 */
public class GitHubLoginSuccessHandler implements AuthenticationSuccessHandler {

    private static final Logger log = LoggerFactory.getLogger(GitHubLoginSuccessHandler.class);

    private final JwtService jwtService;
    private final UserRoles userRoles;

    public GitHubLoginSuccessHandler(JwtService jwtService, UserRoles userRoles) {
        this.jwtService = jwtService;
        this.userRoles = userRoles;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        OAuth2User user = (OAuth2User) authentication.getPrincipal();
        String login = user.getAttribute("login");
        String name = user.getAttribute("name");
        String avatar = user.getAttribute("avatar_url");

        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();

        List<String> roles = userRoles.rolesFor(login);
        if (login == null || roles.isEmpty()) {
            log.warn("Refused sign-in for GitHub user {}: not in security.admins or security.viewers", login);
            response.sendRedirect("/?login=denied&user=" + URLEncoder.encode(String.valueOf(login), StandardCharsets.UTF_8));
            return;
        }

        String token = jwtService.issue(login, name, avatar, roles);
        response.addHeader(HttpHeaders.SET_COOKIE, jwtService.cookie(token, request.isSecure()).toString());
        log.info("GitHub user {} signed in with roles {}", login, roles);
        response.sendRedirect("/");
    }
}
