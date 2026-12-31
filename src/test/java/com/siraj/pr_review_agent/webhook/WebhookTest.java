package com.siraj.pr_review_agent.webhook;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.siraj.pr_review_agent.github.GitHubAuth;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WebhookTest {

    private static final String SECRET = "It's a Secret to Everybody";

    private static String sign(String secret, byte[] body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body));
    }

    private static String event(String action, boolean draft) {
        return """
                {"action":"%s","number":7,
                 "pull_request":{"number":7,"draft":%s,"title":"t"},
                 "repository":{"name":"demo","owner":{"login":"octo"}},
                 "installation":{"id":42}}""".formatted(action, draft);
    }

    @Test
    void signatureMatchesGitHubsDocumentedExample() {
        // Example from GitHub's "Validating webhook deliveries" documentation.
        WebhookSignatureVerifier verifier = new WebhookSignatureVerifier(SECRET, "");
        byte[] body = "Hello, World!".getBytes(StandardCharsets.UTF_8);

        assertTrue(verifier.isValid(body,
                "sha256=757107ea0eb2509fc211221cce984b8a37570b6d7586c22c46f4379c8b043e17"));
        assertFalse(verifier.isValid(body, "sha256=0000"));
        assertFalse(verifier.isValid(body, null));
    }

    @Test
    void withoutSecretTokenModeAcceptsEveryDelivery() {
        assertTrue(new WebhookSignatureVerifier("", "").isValid(new byte[0], null));
    }

    @Test
    void withoutSecretAppModeRefusesEveryDelivery() {
        assertFalse(new WebhookSignatureVerifier("", "12345").isValid(new byte[0], null));
    }

    @Test
    void queuesReviewForOpenedPullRequest() throws Exception {
        ReviewJobRunner runner = mock(ReviewJobRunner.class);
        when(runner.submit("octo", "demo", 7)).thenReturn(true);
        GitHubAuth auth = mock(GitHubAuth.class);
        WebhookController controller = new WebhookController(new WebhookSignatureVerifier(SECRET, ""), runner,
                new ReviewPolicy(0, ""), auth, new JsonMapper());
        byte[] body = event("opened", false).getBytes(StandardCharsets.UTF_8);

        ResponseEntity<String> response = controller.receive("pull_request", sign(SECRET, body), body);

        assertEquals(202, response.getStatusCode().value());
        verify(runner).submit("octo", "demo", 7);
        verify(auth).rememberInstallation("octo", "demo", 42L);   // GitHub App installation seen
    }

    @Test
    void ignoresAccountsNotOnTheAllowList() throws Exception {
        ReviewJobRunner runner = mock(ReviewJobRunner.class);
        WebhookController controller = new WebhookController(new WebhookSignatureVerifier(SECRET, ""), runner,
                new ReviewPolicy(0, "someone-else"), mock(GitHubAuth.class), new JsonMapper());
        byte[] body = event("opened", false).getBytes(StandardCharsets.UTF_8);

        ResponseEntity<String> response = controller.receive("pull_request", sign(SECRET, body), body);

        assertEquals("ignored: account not allowed", response.getBody());
        verify(runner, never()).submit(anyString(), anyString(), anyInt());
    }

    @Test
    void uninstallingTheAppForgetsItsTokens() throws Exception {
        GitHubAuth auth = mock(GitHubAuth.class);
        WebhookController controller = new WebhookController(new WebhookSignatureVerifier(SECRET, ""),
                mock(ReviewJobRunner.class), new ReviewPolicy(0, ""), auth, new JsonMapper());
        byte[] body = """
                {"action":"deleted","installation":{"id":42,"account":{"login":"octo"}}}"""
                .getBytes(StandardCharsets.UTF_8);

        ResponseEntity<String> response = controller.receive("installation", sign(SECRET, body), body);

        assertEquals("installation deleted", response.getBody());
        verify(auth).forgetInstallation(42L);
    }

    @Test
    void rejectsBadSignatureAndIgnoresIrrelevantEvents() throws Exception {
        ReviewJobRunner runner = mock(ReviewJobRunner.class);
        WebhookController controller = new WebhookController(new WebhookSignatureVerifier(SECRET, ""), runner,
                new ReviewPolicy(0, ""), mock(GitHubAuth.class), new JsonMapper());

        byte[] opened = event("opened", false).getBytes(StandardCharsets.UTF_8);
        byte[] closed = event("closed", false).getBytes(StandardCharsets.UTF_8);
        byte[] draft = event("opened", true).getBytes(StandardCharsets.UTF_8);
        byte[] ping = "{}".getBytes(StandardCharsets.UTF_8);

        assertEquals(401, controller.receive("pull_request", sign("wrong", opened), opened).getStatusCode().value());
        assertEquals("pong", controller.receive("ping", sign(SECRET, ping), ping).getBody());
        assertEquals(200, controller.receive("pull_request", sign(SECRET, closed), closed).getStatusCode().value());
        assertEquals(200, controller.receive("pull_request", sign(SECRET, draft), draft).getStatusCode().value());
        verify(runner, never()).submit(anyString(), anyString(), anyInt());
    }
}
