package com.siraj.pr_review_agent.github;

/**
 * A review comment already on the pull request.
 *
 * @param line the line in the current diff; null when the comment is outdated
 */
public record ExistingComment(String path, Integer line, String body) {
}
