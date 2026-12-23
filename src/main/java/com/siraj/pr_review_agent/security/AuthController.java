package com.siraj.pr_review_agent.security;

import java.util.List;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** Tells the UI who is signed in, and signs out. */
@RestController
public class AuthController {

    public record Me(boolean authenticated, String mode, String login, String name, String avatarUrl,
                     List<String> roles, String loginUrl) {
    }

    private final JwtService jwtService;
    private final boolean githubLogin;

    public AuthController(JwtService jwtService,
                          @Value("${security.github-oauth.client-id:}") String clientId,
                          @Value("${security.github-oauth.client-secret:}") String clientSecret) {
        this.jwtService = jwtService;
        this.githubLogin = !clientId.isBlank() && !clientSecret.isBlank();
    }

    @GetMapping("/api/me")
    public Me me(Authentication auth) {
        String mode = githubLogin ? "github" : "local";
        String loginUrl = githubLogin ? "/oauth2/authorization/github" : null;
        if (auth == null || auth instanceof AnonymousAuthenticationToken || !auth.isAuthenticated()) {
            return new Me(false, mode, null, null, null, List.of(), loginUrl);
        }
        return new Me(true, mode, CurrentUser.login(auth), CurrentUser.claim(auth, "name"),
                CurrentUser.claim(auth, "avatar"), CurrentUser.roles(auth), loginUrl);
    }

    /** JWTs can't be revoked server-side; signing out deletes the cookie, and tokens expire after 8 hours. */
    @PostMapping("/auth/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, jwtService.clearedCookie(request.isSecure()).toString())
                .build();
    }
}
