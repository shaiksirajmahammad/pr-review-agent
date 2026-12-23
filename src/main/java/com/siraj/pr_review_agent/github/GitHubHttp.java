package com.siraj.pr_review_agent.github;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Shared HTTP setup for calls to the GitHub API. */
final class GitHubHttp {

    static final String API_URL = "https://api.github.com";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(30);

    private GitHubHttp() {
    }

    /** A builder with timeouts, so a slow GitHub can't hang a request forever. */
    static RestClient.Builder builderWithTimeouts() {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(READ_TIMEOUT);
        return RestClient.builder().requestFactory(factory);
    }

    /** Base URL and the headers GitHub recommends on every request. */
    static RestClient.Builder configure(RestClient.Builder builder) {
        return builder.baseUrl(API_URL)
                .defaultHeader("Accept", "application/vnd.github+json")
                .defaultHeader("X-GitHub-Api-Version", "2022-11-28");
    }
}
