package com.siraj.pr_review_agent.web;

import com.siraj.pr_review_agent.github.BadRequestException;

/** Shared validation for the owner / repo / PR number request parameters. */
public final class PullRequestParams {

    private PullRequestParams() {
    }

    public static void validate(String owner, String repo, int pr) {
        if (owner == null || owner.isBlank() || repo == null || repo.isBlank() || pr < 1) {
            throw new BadRequestException("Provide owner, repo and a positive PR number");
        }
    }
}
