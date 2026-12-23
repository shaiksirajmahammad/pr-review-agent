package com.siraj.pr_review_agent.security;

import java.util.List;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** Reads who is calling from Spring Security's {@link Authentication}. */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static String login(Authentication auth) {
        return auth == null ? "anonymous" : auth.getName();
    }

    public static boolean isAdmin(Authentication auth) {
        return hasRole(auth, UserRoles.ADMIN);
    }

    public static boolean hasRole(Authentication auth, String role) {
        return auth != null && auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(("ROLE_" + role)::equals);
    }

    public static List<String> roles(Authentication auth) {
        if (auth == null) {
            return List.of();
        }
        return auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(a -> a.startsWith("ROLE_"))
                .map(a -> a.substring(5))
                .toList();
    }

    /** A claim from the JWT, e.g. "name" or "avatar"; null when not signed in with a JWT. */
    public static String claim(Authentication auth, String name) {
        return auth instanceof JwtAuthenticationToken jwt ? jwt.getToken().getClaimAsString(name) : null;
    }
}
