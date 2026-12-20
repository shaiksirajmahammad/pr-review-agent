package com.siraj.pr_review_agent.review;

/** The AI model call failed or returned nothing usable. Mapped to HTTP 502. */
public class ModelFailureException extends RuntimeException {

    public ModelFailureException(String message, Throwable cause) {
        super(message, cause);
    }
}
