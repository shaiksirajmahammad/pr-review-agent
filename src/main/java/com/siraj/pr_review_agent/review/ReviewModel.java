package com.siraj.pr_review_agent.review;

/**
 * The AI model that reviews a batch of diffs. Behind an interface so the review flow
 * can be tested with a fake model, and the provider swapped without touching it.
 */
public interface ReviewModel {

    /**
     * @param tools object whose {@code @Tool} methods the model may call for more context
     */
    Result review(String systemPrompt, String userPrompt, Object tools);

    record Result(ReviewReport report, long totalTokens) {
    }
}
