package com.siraj.pr_review_agent.web;

/** The signed-in user lacks the role for this action. Mapped to HTTP 403. */
public class ForbiddenException extends RuntimeException {

    public ForbiddenException(String message) {
        super(message);
    }
}
