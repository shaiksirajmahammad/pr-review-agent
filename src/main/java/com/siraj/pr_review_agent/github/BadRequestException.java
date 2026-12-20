package com.siraj.pr_review_agent.github;

/** Invalid input from a caller (or from the model, via a tool). Mapped to HTTP 400. */
public class BadRequestException extends RuntimeException {

    public BadRequestException(String message) {
        super(message);
    }
}
