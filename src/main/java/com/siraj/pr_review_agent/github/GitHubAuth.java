package com.siraj.pr_review_agent.github;

/**
 * Supplies the token for GitHub API calls on a repository. Two modes:
 * <ul>
 *   <li><b>Personal token</b>: one fixed token for everything. Simple; for running locally.</li>
 *   <li><b>GitHub App</b>: a short-lived token per installation, so anyone can install the app
 *       on their repositories without sharing a token. See {@link GitHubAppAuth}.</li>
 * </ul>
 */
public interface GitHubAuth {

    /** Token for calls on this repository, or null to call anonymously. */
    String tokenFor(String owner, String repo);

    /** Human-readable mode, shown in the log and the UI. */
    String mode();

    /** A webhook told us which installation a repository belongs to. */
    default void rememberInstallation(String owner, String repo, long installationId) {
    }

    /** The app was uninstalled: drop anything cached for that installation. */
    default void forgetInstallation(long installationId) {
    }

    static GitHubAuth personalToken(String token) {
        String value = token == null || token.isBlank() ? null : token.trim();
        return new GitHubAuth() {
            @Override
            public String tokenFor(String owner, String repo) {
                return value;
            }

            @Override
            public String mode() {
                return value == null ? "no token (anonymous)" : "personal token";
            }
        };
    }
}
