package com.siraj.pr_review_agent.review;

import java.util.List;

/**
 * Per-repository settings from {@code .pr-review.yml}.
 *
 * @param enabled      false turns automatic and manual reviews off for the repository
 * @param ignore       extra Ant-style path patterns to skip, e.g. {@code docs/**}
 * @param minSeverity  findings below this severity are dropped
 * @param instructions extra guidance for the reviewer, e.g. team conventions
 */
public record RepoConfig(boolean enabled, List<String> ignore, Severity minSeverity, String instructions) {

    public static RepoConfig defaults() {
        return new RepoConfig(true, List.of(), Severity.MINOR, "");
    }
}
