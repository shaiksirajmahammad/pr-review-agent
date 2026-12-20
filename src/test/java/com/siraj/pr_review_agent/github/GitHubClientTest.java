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

    private MockRestServiceServer server;
    private GitHubClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new GitHubClient(builder, "test-token");
    }

    @Test
    void postReviewPinsTheReviewedCommit() {
        server.expect(requestTo("https://api.github.com/repos/octo/demo/pulls/7/reviews"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer test-token"))
                .andExpect(jsonPath("$.commit_id").value(SHA))
                .andExpect(jsonPath("$.event").value("COMMENT"))
                .andExpect(jsonPath("$.body").value("Looks good"))
                .andRespond(withSuccess());

        client.postReview("octo", "demo", 7, SHA, "Looks good");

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
                .andRespond(withSuccess("[{\"filename\":\"Last.java\",\"patch\":\"@@ -1 +1 @@\"}]",
                        MediaType.APPLICATION_JSON));

        List<ChangedFile> files = client.listPrFiles("octo", "demo", 7);

        assertEquals(101, files.size());
        assertEquals("Last.java", files.get(100).filename());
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
    void rejectsShortSha() {
        assertThrows(BadRequestException.class,
                () -> client.postReview("octo", "demo", 7, "abc123", "Looks good"));
    }
}
