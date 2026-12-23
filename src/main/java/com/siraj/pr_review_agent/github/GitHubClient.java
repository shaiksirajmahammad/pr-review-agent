package com.siraj.pr_review_agent.github;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** The GitHub REST API calls the reviewer uses. */
@Component
public class GitHubClient {

    private static final int PAGE_SIZE = 100;
    // GitHub's PR files endpoint returns at most 3000 files.
    private static final int MAX_PAGES = 30;

    private final RestClient client;
    private final GitHubAuth auth;

    @Autowired
    public GitHubClient(GitHubAuth auth) {
        this(GitHubHttp.builderWithTimeouts(), auth);
    }

    /** Lets tests bind a mock server to the builder. */
    GitHubClient(RestClient.Builder builder, GitHubAuth auth) {
        this.client = GitHubHttp.configure(builder).build();
        this.auth = auth;
    }

    /** Adds the token for this repository (personal token or GitHub App installation token). */
    private Consumer<HttpHeaders> authFor(String owner, String repo) {
        String token = auth.tokenFor(owner, repo);
        return headers -> {
            if (token != null) {
                headers.setBearerAuth(token);
            }
        };
    }

    // ---- Pull request -------------------------------------------------------------------

    private record Ref(String sha) {}
    private record PullRequestJson(Ref head, Ref base, Boolean draft) {}

    public PullRequest getPullRequest(String owner, String repo, int pr) {
        PullRequestJson json = client.get()
                .uri("/repos/{owner}/{repo}/pulls/{pr}", owner, repo, pr)
                .headers(authFor(owner, repo))
                .retrieve()
                .body(PullRequestJson.class);

        if (json == null || json.head() == null || json.head().sha() == null
                || json.base() == null || json.base().sha() == null) {
            throw new IllegalStateException("GitHub did not return commit SHAs for PR #" + pr);
        }
        return new PullRequest(json.head().sha(), json.base().sha(), Boolean.TRUE.equals(json.draft()));
    }

    public List<ChangedFile> listPrFiles(String owner, String repo, int prNumber) {
        List<ChangedFile> all = new ArrayList<>();
        for (int page = 1; page <= MAX_PAGES; page++) {
            ChangedFile[] files = client.get()
                    .uri("/repos/{owner}/{repo}/pulls/{prNumber}/files?per_page={size}&page={page}",
                            owner, repo, prNumber, PAGE_SIZE, page)
                    .headers(authFor(owner, repo))
                .retrieve()
                    .body(ChangedFile[].class);

            if (files == null) {
                throw new IllegalStateException("GitHub returned an empty response body");
            }
            all.addAll(List.of(files));
            if (files.length < PAGE_SIZE) {
                break;
            }
        }
        return List.copyOf(all);
    }

    // ---- Repository content -------------------------------------------------------------

    public String getFileContent(String owner, String repo, String path, String commitSha) {
        requireFullSha(commitSha);
        if (path == null || path.isBlank()) {
            throw new BadRequestException("File path must not be empty");
        }

        String[] segments = (path.startsWith("/") ? path.substring(1) : path).split("/");
        for (String segment : segments) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                throw new BadRequestException("Invalid file path: " + path);
            }
        }

        return client.get()
                .uri(builder -> builder
                        .pathSegment("repos", owner, repo, "contents")
                        .pathSegment(segments)
                        .queryParam("ref", commitSha)
                        .build())
                .accept(MediaType.parseMediaType("application/vnd.github.raw+json"))
                .headers(authFor(owner, repo))
                .retrieve()
                .body(String.class);
    }

    private record SearchHit(String path) {}
    private record SearchResult(List<SearchHit> items) {}

    /** Code search covers only the default branch and needs a token. */
    public List<String> searchCode(String owner, String repo, String methodName) {
        if (methodName == null || methodName.isBlank()) {
            throw new BadRequestException("Method name must not be empty");
        }
        String query = methodName + " repo:" + owner + "/" + repo;

        SearchResult result = client.get()
                .uri(builder -> builder
                        .path("/search/code")
                        .queryParam("q", "{query}")
                        .build(query))
                .headers(authFor(owner, repo))
                .retrieve()
                .body(SearchResult.class);

        if (result == null) {
            throw new IllegalStateException("GitHub returned an empty search response");
        }
        if (result.items() == null) {
            return List.of();
        }
        return result.items().stream()
                .map(SearchHit::path)
                .toList();
    }

    // ---- Reviews ------------------------------------------------------------------------

    /** Review comments already on the pull request, from any author. */
    public List<ExistingComment> listReviewComments(String owner, String repo, int pr) {
        List<ExistingComment> all = new ArrayList<>();
        for (int page = 1; page <= MAX_PAGES; page++) {
            ExistingComment[] comments = client.get()
                    .uri("/repos/{owner}/{repo}/pulls/{pr}/comments?per_page={size}&page={page}",
                            owner, repo, pr, PAGE_SIZE, page)
                    .headers(authFor(owner, repo))
                .retrieve()
                    .body(ExistingComment[].class);

            if (comments == null) {
                throw new IllegalStateException("GitHub returned an empty response body");
            }
            all.addAll(List.of(comments));
            if (comments.length < PAGE_SIZE) {
                break;
            }
        }
        return List.copyOf(all);
    }

    /**
     * Posts one review: a summary body plus comments on individual lines. The review is
     * pinned to the commit that was reviewed, so it stays attached to that code even if
     * the PR gets new commits in the meantime.
     */
    public void postReview(String owner, String repo, int pr, String commitSha,
                           String body, List<InlineComment> comments) {
        requireFullSha(commitSha);
        if (body == null || body.isBlank()) {
            throw new BadRequestException("Review body must not be empty");
        }

        List<Map<String, Object>> commentJson = new ArrayList<>();
        for (InlineComment c : comments) {
            Map<String, Object> json = new LinkedHashMap<>();
            json.put("path", c.path());
            json.put("line", c.line());
            json.put("side", "RIGHT");
            json.put("body", c.body());
            commentJson.add(json);
        }

        Map<String, Object> request = new LinkedHashMap<>();
        request.put("commit_id", commitSha);
        request.put("event", "COMMENT");
        request.put("body", body);
        request.put("comments", commentJson);

        client.post()
                .uri("/repos/{owner}/{repo}/pulls/{pr}/reviews", owner, repo, pr)
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .headers(authFor(owner, repo))
                .retrieve()
                .toBodilessEntity();
    }

    /** A plain comment on the pull request's conversation (not tied to code). */
    public void postIssueComment(String owner, String repo, int pr, String body) {
        client.post()
                .uri("/repos/{owner}/{repo}/issues/{pr}/comments", owner, repo, pr)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("body", body))
                .headers(authFor(owner, repo))
                .retrieve()
                .toBodilessEntity();
    }

    private static void requireFullSha(String commitSha) {
        if (commitSha == null || !commitSha.matches("[0-9a-fA-F]{40}")) {
            throw new BadRequestException("Expected a full 40-character commit SHA");
        }
    }
}
