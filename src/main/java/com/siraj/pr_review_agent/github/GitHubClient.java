package com.siraj.pr_review_agent.github;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class GitHubClient {

    private static final int PAGE_SIZE = 100;
    // GitHub's PR files endpoint returns at most 3000 files.
    private static final int MAX_PAGES = 30;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(30);

    private final RestClient client;

    @Autowired
    public GitHubClient(@Value("${github.token:}") String token) {
        this(RestClient.builder().requestFactory(timeoutRequestFactory()), token);
    }

    /** Lets tests bind a mock server to the builder. */
    GitHubClient(RestClient.Builder builder, String token) {
        builder.baseUrl("https://api.github.com")
                .defaultHeader("Accept", "application/vnd.github+json")
                .defaultHeader("X-GitHub-Api-Version", "2022-11-28");
        if (token != null && !token.isBlank()) {
            builder.defaultHeader("Authorization", "Bearer " + token);
        }
        this.client = builder.build();
    }

    private static JdkClientHttpRequestFactory timeoutRequestFactory() {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(READ_TIMEOUT);
        return factory;
    }

    public List<ChangedFile> listPrFiles(String owner, String repo, int prNumber) {
        List<ChangedFile> all = new ArrayList<>();
        for (int page = 1; page <= MAX_PAGES; page++) {
            ChangedFile[] files = client.get()
                    .uri("/repos/{owner}/{repo}/pulls/{prNumber}/files?per_page={size}&page={page}",
                            owner, repo, prNumber, PAGE_SIZE, page)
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
                .retrieve()
                .body(String.class);
    }

    /**
     * Posts a review comment pinned to the commit that was reviewed, so it stays
     * attached to that code even if the PR gets new commits in the meantime.
     */
    public void postReview(String owner, String repo, int pr, String commitSha, String comment) {
        requireFullSha(commitSha);
        if (comment == null || comment.isBlank()) {
            throw new BadRequestException("Review comment must not be empty");
        }
        client.post()
                .uri("/repos/{owner}/{repo}/pulls/{pr}/reviews", owner, repo, pr)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("commit_id", commitSha, "event", "COMMENT", "body", comment))
                .retrieve()
                .toBodilessEntity();
    }

    private record SearchHit(String path) {}
    private record SearchResult(List<SearchHit> items) {}

    public List<String> searchCode(String owner, String repo, String methodName) {
        if (methodName == null || methodName.isBlank()) {
            throw new BadRequestException("Method name must not be empty");
        }
        String query = methodName + " repo:" + owner + "/" + repo + " language:Java";

        SearchResult result = client.get()
                .uri(builder -> builder
                        .path("/search/code")
                        .queryParam("q", "{query}")
                        .build(query))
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

    private record PullRequestHead(String sha) {}
    private record PullRequestInfo(PullRequestHead head) {}

    public String getHeadSha(String owner, String repo, int pr) {
        PullRequestInfo pullRequest = client.get()
                .uri("/repos/{owner}/{repo}/pulls/{pr}", owner, repo, pr)
                .retrieve()
                .body(PullRequestInfo.class);

        if (pullRequest == null || pullRequest.head() == null
                || pullRequest.head().sha() == null) {
            throw new IllegalStateException("GitHub did not return a head SHA for PR #" + pr);
        }

        return pullRequest.head().sha();
    }

    private static void requireFullSha(String commitSha) {
        if (commitSha == null || !commitSha.matches("[0-9a-fA-F]{40}")) {
            throw new BadRequestException("Expected a full 40-character commit SHA");
        }
    }
}
