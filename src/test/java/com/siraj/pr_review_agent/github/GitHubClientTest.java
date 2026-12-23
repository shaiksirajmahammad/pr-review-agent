package com.siraj.pr_review_agent.github;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class GitHubClientTest {

    private static final String SHA = "c6a4f76feb6ca0075279ea67423752d384068a8d";
    private static final String BASE_SHA = "1111111111111111111111111111111111111111";

    private MockRestServiceServer server;
    private GitHubClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new GitHubClient(builder, GitHubAuth.personalToken("test-token"));
    }

    @Test
    void postReviewSendsSummaryAndInlineCommentsPinnedToCommit() {
        server.expect(requestTo("https://api.github.com/repos/octo/demo/pulls/7/reviews"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer test-token"))
                .andExpect(jsonPath("$.commit_id").value(SHA))
                .andExpect(jsonPath("$.event").value("COMMENT"))
                .andExpect(jsonPath("$.body").value("Summary"))
                .andExpect(jsonPath("$.comments[0].path").value("src/Main.java"))
                .andExpect(jsonPath("$.comments[0].line").value(12))
                .andExpect(jsonPath("$.comments[0].side").value("RIGHT"))
                .andExpect(jsonPath("$.comments[0].body").value("Null check missing"))
                .andRespond(withSuccess());

        client.postReview("octo", "demo", 7, SHA, "Summary",
                List.of(new InlineComment("src/Main.java", 12, "Null check missing")));

        server.verify();
    }

    @Test
    void getPullRequestReadsHeadBaseAndDraft() {
        server.expect(requestTo("https://api.github.com/repos/octo/demo/pulls/7"))
                .andRespond(withSuccess("""
                        {"number":7,"draft":true,"head":{"sha":"%s","ref":"feature"},
                         "base":{"sha":"%s","ref":"main"}}""".formatted(SHA, BASE_SHA),
                        MediaType.APPLICATION_JSON));

        PullRequest pr = client.getPullRequest("octo", "demo", 7);

        assertEquals(new PullRequest(SHA, BASE_SHA, true), pr);
        server.verify();
    }

    @Test
    void listReviewCommentsReadsPathLineAndBody() {
        server.expect(requestTo("https://api.github.com/repos/octo/demo/pulls/7/comments?per_page=100&page=1"))
                .andRespond(withSuccess("""
                        [{"id":1,"path":"A.java","line":5,"body":"hi"},
                         {"id":2,"path":"B.java","line":null,"body":"outdated"}]""",
                        MediaType.APPLICATION_JSON));

        List<ExistingComment> comments = client.listReviewComments("octo", "demo", 7);

        assertEquals(List.of(new ExistingComment("A.java", 5, "hi"),
                new ExistingComment("B.java", null, "outdated")), comments);
        server.verify();
    }

    @Test
    void listPrFilesFollowsPages() {
        StringBuilder fullPage = new StringBuilder("[");
        for (int i = 0; i < 100; i++) {
            fullPage.append(i == 0 ? "" : ",").append("{\"filename\":\"F").append(i).append(".java\"}");
        }
        fullPage.append("]");

        server.expect(requestTo("https://api.github.com/repos/octo/demo/pulls/7/files?per_page=100&page=1"))
                .andRespond(withSuccess(fullPage.toString(), MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://api.github.com/repos/octo/demo/pulls/7/files?per_page=100&page=2"))
                .andRespond(withSuccess("[{\"filename\":\"Last.java\",\"status\":\"modified\",\"patch\":\"@@ -1 +1 @@\"}]",
                        MediaType.APPLICATION_JSON));

        List<ChangedFile> files = client.listPrFiles("octo", "demo", 7);

        assertEquals(101, files.size());
        assertEquals("Last.java", files.get(100).filename());
        assertEquals("modified", files.get(100).status());
        server.verify();
    }

    @Test
    void getFileContentReadsAtCommit() {
        server.expect(requestTo("https://api.github.com/repos/octo/demo/contents/src/Main.java?ref=" + SHA))
                .andRespond(withSuccess("class Main {}", MediaType.TEXT_PLAIN));

        assertEquals("class Main {}", client.getFileContent("octo", "demo", "/src/Main.java", SHA));
        server.verify();
    }

    @Test
    void getFileContentRejectsPathTraversal() {
        assertThrows(BadRequestException.class,
                () -> client.getFileContent("octo", "demo", "src/../../secrets", SHA));
        assertThrows(BadRequestException.class,
                () -> client.getFileContent("octo", "demo", "src//Main.java", SHA));
    }

    @Test
    void usesTheTokenForTheRepositoryBeingCalled() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer appServer = MockRestServiceServer.bindTo(builder).build();
        GitHubAuth perRepo = new GitHubAuth() {
            @Override public String tokenFor(String owner, String repo) { return "token-for-" + repo; }
            @Override public String mode() { return "test"; }
        };
        GitHubClient appClient = new GitHubClient(builder, perRepo);

        appServer.expect(requestTo("https://api.github.com/repos/octo/one/issues/3/comments"))
                .andExpect(header("Authorization", "Bearer token-for-one"))
                .andExpect(jsonPath("$.body").value("hello"))
                .andRespond(withSuccess());

        appClient.postIssueComment("octo", "one", 3, "hello");
        appServer.verify();
    }

    @Test
    void rejectsShortSha() {
        assertThrows(BadRequestException.class,
                () -> client.postReview("octo", "demo", 7, "abc123", "Looks good", List.of()));
    }
}
