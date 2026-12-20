package com.siraj.pr_review_agent.github;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

/** Turns GitHub API failures into a readable 502 response instead of a bare 500. */
@RestControllerAdvice
public class GitHubErrorHandler {

    @ExceptionHandler(RestClientResponseException.class)
    public ProblemDetail handleGitHubError(RestClientResponseException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_GATEWAY,
                "GitHub API returned " + e.getStatusCode().value() + ": " + e.getStatusText());
        problem.setTitle("GitHub request failed");
        problem.setProperty("githubStatus", e.getStatusCode().value());
        return problem;
    }

    @ExceptionHandler(ResourceAccessException.class)
    public ProblemDetail handleGitHubUnreachable(ResourceAccessException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.GATEWAY_TIMEOUT, "GitHub did not respond in time or could not be reached");
        problem.setTitle("GitHub request failed");
        return problem;
    }

    @ExceptionHandler(BadRequestException.class)
    public ProblemDetail handleBadInput(BadRequestException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }
}
