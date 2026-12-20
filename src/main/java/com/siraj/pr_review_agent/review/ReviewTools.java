package com.siraj.pr_review_agent.review;

import java.util.List;

import com.siraj.pr_review_agent.github.BadRequestException;
import com.siraj.pr_review_agent.github.GitHubClient;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Tools the model may call while reviewing, for context beyond the diff. Built fresh for
 * each review and bound to one repository and commit, so the model can't read elsewhere.
 * Failures are returned to the model as text, so one bad call doesn't fail the review.
 */
public class ReviewTools {

    /** Whole files longer than this are cut, to protect the model's context. */
    static final int MAX_FILE_CHARS = 60_000;

    private final GitHubClient gitHub;
    private final String owner;
    private final String repo;
    private final String commitSha;

    public ReviewTools(GitHubClient gitHub, String owner, String repo, String commitSha) {
        this.gitHub = gitHub;
        this.owner = owner;
        this.repo = repo;
        this.commitSha = commitSha;
    }

    @Tool(description = "Read the full content of a file at the commit being reviewed. "
            + "Use it when the diff alone is not enough to judge a change.")
    public String getFileContent(
            @ToolParam(description = "Path relative to the repository root, e.g. src/main/java/App.java")
            String path) {
        try {
            String content = gitHub.getFileContent(owner, repo, path, commitSha);
            if (content != null && content.length() > MAX_FILE_CHARS) {
                return content.substring(0, MAX_FILE_CHARS)
                        + "\n[file truncated after " + MAX_FILE_CHARS + " characters]";
            }
            return content;
        } catch (RestClientResponseException e) {
            return "Could not read " + path + ": GitHub returned " + e.getStatusCode().value();
        } catch (BadRequestException | RestClientException e) {
            return "Could not read " + path + ": " + e.getMessage();
        }
    }

    @Tool(description = "Search the repository's default branch for an identifier such as a "
            + "method or class name, and return the paths of matching files. Results may be incomplete.")
    public List<String> searchCode(
            @ToolParam(description = "The identifier to search for") String identifier) {
        try {
            return gitHub.searchCode(owner, repo, identifier);
        } catch (RestClientException | BadRequestException e) {
            return List.of("Search failed: " + e.getMessage());
        }
    }
}
