package com.siraj.pr_review_agent.github;

/**
 * The parts of a pull request the reviewer needs.
 *
 * @param headSha latest commit of the PR branch (the code being reviewed)
 * @param baseSha commit of the target branch (where trusted settings are read from)
 */
public record PullRequest(String headSha, String baseSha, boolean draft) {
}
