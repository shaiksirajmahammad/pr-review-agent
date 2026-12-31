package com.siraj.pr_review_agent.security;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletRequestWrapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Used only when "Sign in with GitHub" is not configured: requests from this machine are
 * treated as the admin user "local", so running the app on your own computer needs no
 * login. Requests from anywhere else stay anonymous and are refused.
 * <p>
 * Forwarding headers are never trusted here: anyone can send {@code X-Forwarded-For: 127.0.0.1}.
 * So the real connection is checked, and a request that came through a proxy is not local.
 */
public class LocalModeFilter extends OncePerRequestFilter {

    public static final String LOCAL_USER = "local";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        Authentication current = SecurityContextHolder.getContext().getAuthentication();
        // By now Spring has usually set an "anonymous" placeholder; treat that as not signed in.
        boolean signedIn = current != null && !(current instanceof AnonymousAuthenticationToken);
        if (!signedIn && isFromThisMachine(request)) {
            var auth = new UsernamePasswordAuthenticationToken(LOCAL_USER, null, List.of(
                    new SimpleGrantedAuthority("ROLE_" + UserRoles.ADMIN),
                    new SimpleGrantedAuthority("ROLE_" + UserRoles.VIEWER)));
            SecurityContextHolder.getContext().setAuthentication(auth);
        }
        chain.doFilter(request, response);
    }

    /**
     * Spring's ForwardedHeaderFilter wraps the request, replaces its address with the one from
     * the headers and hides those headers, so look at the original request underneath.
     */
    private static boolean isFromThisMachine(HttpServletRequest request) {
        ServletRequest original = request;
        while (original instanceof ServletRequestWrapper wrapper) {
            original = wrapper.getRequest();
        }
        return original instanceof HttpServletRequest http
                && http.getHeader("Forwarded") == null
                && http.getHeader("X-Forwarded-For") == null
                && isLoopback(http.getRemoteAddr());
    }

    static boolean isLoopback(String address) {
        // getRemoteAddr() is always an IP literal, so getByName does no DNS lookup.
        try {
            return address != null && InetAddress.getByName(address).isLoopbackAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
