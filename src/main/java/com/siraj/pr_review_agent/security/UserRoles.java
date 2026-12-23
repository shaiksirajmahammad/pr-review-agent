package com.siraj.pr_review_agent.security;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Who may use the dashboard, by GitHub username:
 * <ul>
 *   <li><b>admin</b>: everything, including posting reviews on GitHub</li>
 *   <li><b>viewer</b>: preview reviews and browse the history, but not post</li>
 * </ul>
 * {@code security.viewers=*} lets every GitHub user in as a viewer. Anyone not listed is refused.
 */
@Component
public class UserRoles {

    public static final String ADMIN = "ADMIN";
    public static final String VIEWER = "VIEWER";

    private final Set<String> admins;
    private final Set<String> viewers;
    private final boolean everyoneCanView;

    public UserRoles(@Value("${security.admins:}") String admins,
                     @Value("${security.viewers:}") String viewers) {
        this.admins = parse(admins);
        this.viewers = parse(viewers);
        this.everyoneCanView = this.viewers.contains("*");
    }

    /** Roles for a GitHub user; empty means not allowed in. Admins are viewers too. */
    public List<String> rolesFor(String login) {
        String key = login == null ? "" : login.toLowerCase(Locale.ROOT);
        if (admins.contains(key)) {
            return List.of(ADMIN, VIEWER);
        }
        if (everyoneCanView || viewers.contains(key)) {
            return List.of(VIEWER);
        }
        return List.of();
    }

    public boolean hasAdmins() {
        return !admins.isEmpty();
    }

    private static Set<String> parse(String list) {
        return Arrays.stream(list.split(","))
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }
}
