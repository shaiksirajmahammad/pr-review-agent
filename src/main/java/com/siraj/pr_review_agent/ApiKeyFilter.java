package com.siraj.pr_review_agent;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Every endpoint acts with the server's GitHub token, so callers must be trusted.
 * <ul>
 *   <li>If {@code app.api-key} is set, each request must send it in the {@code X-API-Key} header.</li>
 *   <li>If it is not set, only requests from this machine (loopback) are accepted.</li>
 * </ul>
 */
@Component
public class ApiKeyFilter extends OncePerRequestFilter {

    static final String HEADER = "X-API-Key";

    private final byte[] apiKey;

    public ApiKeyFilter(@Value("${app.api-key:}") String apiKey) {
        this.apiKey = apiKey == null || apiKey.isBlank()
                ? null
                : apiKey.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        if (isAllowed(request)) {
            chain.doFilter(request, response);
            return;
        }
        response.sendError(HttpServletResponse.SC_UNAUTHORIZED,
                apiKey == null
                        ? "Set APP_API_KEY to allow requests from other machines"
                        : "Missing or invalid " + HEADER + " header");
    }

    private boolean isAllowed(HttpServletRequest request) {
        if (apiKey == null) {
            return isLoopback(request.getRemoteAddr());
        }
        String supplied = request.getHeader(HEADER);
        return supplied != null
                && MessageDigest.isEqual(apiKey, supplied.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean isLoopback(String address) {
        // getRemoteAddr() is always an IP literal, so getByName does no DNS lookup.
        try {
            return address != null && InetAddress.getByName(address).isLoopbackAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
