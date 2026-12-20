package com.siraj.pr_review_agent.github;

/** A review comment to post on one line of the new version of a file. */
public record InlineComment(String path, int line, String body) {
}
