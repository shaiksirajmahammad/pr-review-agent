package com.siraj.pr_review_agent.review;

/** A changed file that was not sent to the model, and why. */
public record SkippedFile(String filename, String reason) {
}
