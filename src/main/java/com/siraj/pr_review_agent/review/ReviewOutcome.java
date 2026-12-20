package com.siraj.pr_review_agent.review;

import java.util.List;

/**
 * The result of reviewing one pull request: returned to the UI and recorded for
 * webhook-triggered reviews.
 *
 * @param commitSha    the commit that was reviewed
 * @param reviewed     false if the review was skipped (turned off, nothing to review)
 * @param posted       whether a review was posted on GitHub
 * @param summary      overall summary, or the reason nothing was reviewed
 * @param findings     every finding, with where it ended up
 * @param skippedFiles changed files that were not reviewed, with the reason
 */
public record ReviewOutcome(String commitSha, boolean reviewed, boolean posted, String summary,
                            List<ReviewedFinding> findings, List<SkippedFile> skippedFiles,
                            Stats stats) {

    /** Where a finding ended up. */
    public enum Placement {
        /** Posted (or, in preview, would be posted) as a comment on its line. */
        INLINE,
        /** Has no valid line in the diff, so it goes in the summary under "Other notes". */
        SUMMARY,
        /** An earlier review already commented on this line, so it was not repeated. */
        ALREADY_POSTED
    }

    public record ReviewedFinding(String file, Integer line, Severity severity,
                                  String message, String suggestion, Placement placement) {
    }

    public record Stats(int filesReviewed, int filesSkipped, int modelCalls,
                        long totalTokens, long durationMillis) {
    }

    static ReviewOutcome notReviewed(String commitSha, String reason,
                                     List<SkippedFile> skippedFiles, long durationMillis) {
        return new ReviewOutcome(commitSha, false, false, reason, List.of(), skippedFiles,
                new Stats(0, skippedFiles.size(), 0, 0, durationMillis));
    }
}
