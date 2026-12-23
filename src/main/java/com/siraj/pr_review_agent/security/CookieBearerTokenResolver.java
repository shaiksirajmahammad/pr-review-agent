package com.siraj.pr_review_agent.security;

import java.util.Set;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;

/**
 * Finds the JWT in the {@code Authorization: Bearer} header (for scripts and API clients) or
 * else in the login cookie (for the browser).
 * <p>
 * Public pages are skipped on purpose: an expired cookie must not stop the page, the login
 * flow, logout or the webhook from working.
 */
public class CookieBearerTokenResolver implements BearerTokenResolver {

    private static final Set<String> PUBLIC_EXACT = Set.of("/", "/index.html", "/favicon.ico", "/auth/logout");
    private static final String[] PUBLIC_PREFIXES = {"/oauth2/", "/login/", "/webhook/"};

    private final DefaultBearerTokenResolver headerResolver = new DefaultBearerTokenResolver();

    @Override
    public String resolve(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (PUBLIC_EXACT.contains(path)) {
            return null;
        }
        for (String prefix : PUBLIC_PREFIXES) {
            if (path.startsWith(prefix)) {
                return null;
            }
        }
        String fromHeader = headerResolver.resolve(request);
        if (fromHeader != null) {
            return fromHeader;
        }
        if (request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if (JwtService.COOKIE.equals(cookie.getName()) && !cookie.getValue().isBlank()) {
                    return cookie.getValue();
                }
            }
        }
        return null;
    }
}
