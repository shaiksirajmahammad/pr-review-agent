package com.siraj.pr_review_agent.web;

import com.siraj.pr_review_agent.github.BadRequestException;
import com.siraj.pr_review_agent.review.ModelFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

/** Turns failures into readable JSON errors (RFC 9457 problem details) for the UI. */
@RestControllerAdvice
public class ApiErrorHandler {

    @ExceptionHandler(RestClientResponseException.class)
    public ProblemDetail handleGitHubError(RestClientResponseException e) {
        int status = e.getStatusCode().value();
        String hint = switch (status) {
            case 401 -> " (check GITHUB_TOKEN, or the GitHub App ID and private key)";
            case 403 -> " (token lacks permission, or rate limit reached)";
            case 404 -> " (repository or pull request not found, or the token can't see it)";
            case 422 -> " (GitHub rejected the request)";
            default -> "";
        };
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_GATEWAY, "GitHub API returned " + status + ": " + e.getStatusText() + hint);
        problem.setTitle("GitHub request failed");
        problem.setProperty("githubStatus", status);
        return problem;
    }

    @ExceptionHandler(ResourceAccessException.class)
    public ProblemDetail handleGitHubUnreachable(ResourceAccessException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.GATEWAY_TIMEOUT, "GitHub did not respond in time or could not be reached");
        problem.setTitle("GitHub request failed");
        return problem;
    }

    @ExceptionHandler(ModelFailureException.class)
    public ProblemDetail handleModelFailure(ModelFailureException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY, e.getMessage());
        problem.setTitle("AI model request failed");
        return problem;
    }

    @ExceptionHandler(ForbiddenException.class)
    public ProblemDetail handleForbidden(ForbiddenException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, e.getMessage());
    }

    @ExceptionHandler(NotFoundException.class)
    public ProblemDetail handleNotFound(NotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(BadRequestException.class)
    public ProblemDetail handleBadInput(BadRequestException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }
}
