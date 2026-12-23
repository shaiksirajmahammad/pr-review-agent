package com.siraj.pr_review_agent.webhook;

import java.util.Set;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.siraj.pr_review_agent.github.GitHubAuth;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Receives GitHub webhook deliveries and reviews pull requests automatically when they are
 * opened, get new commits, are reopened, or leave draft.
 */
@RestController
public class WebhookController {

    private static final Logger log = LoggerFactory.getLogger(WebhookController.class);
    private static final Set<String> REVIEW_ACTIONS =
            Set.of("opened", "synchronize", "reopened", "ready_for_review");

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PullRequestEvent(String action,
                            @JsonProperty("pull_request") PullRequestPayload pullRequest,
                            RepositoryPayload repository,
                            InstallationPayload installation) {
    }

    /** Sent when the GitHub App is installed, uninstalled, suspended, ... */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record InstallationEvent(String action, InstallationPayload installation) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record InstallationPayload(Long id, OwnerPayload account) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PullRequestPayload(int number, boolean draft) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RepositoryPayload(String name, OwnerPayload owner) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record OwnerPayload(String login) {
    }

    private final WebhookSignatureVerifier verifier;
    private final ReviewJobRunner jobRunner;
    private final ReviewPolicy policy;
    private final GitHubAuth auth;
    private final JsonMapper jsonMapper;

    public WebhookController(WebhookSignatureVerifier verifier, ReviewJobRunner jobRunner,
                             ReviewPolicy policy, GitHubAuth auth, JsonMapper jsonMapper) {
        this.verifier = verifier;
        this.jobRunner = jobRunner;
        this.policy = policy;
        this.auth = auth;
        this.jsonMapper = jsonMapper;
    }

    /** The body is read as raw bytes because the signature is computed over the exact bytes sent. */
    @PostMapping("/webhook/github")
    public ResponseEntity<String> receive(
            @RequestHeader(value = "X-GitHub-Event", required = false) String event,
            @RequestHeader(value = "X-Hub-Signature-256", required = false) String signature,
            @RequestBody(required = false) byte[] body) {

        byte[] payload = body == null ? new byte[0] : body;
        if (!verifier.isValid(payload, signature)) {
            log.warn("Rejected a webhook delivery with a missing or wrong signature");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("invalid signature");
        }
        if ("ping".equals(event)) {
            return ResponseEntity.ok("pong");
        }
        if ("installation".equals(event)) {
            return handleInstallation(payload);
        }
        if (!"pull_request".equals(event)) {
            return ResponseEntity.ok("ignored: event " + event);
        }

        PullRequestEvent e;
        try {
            e = jsonMapper.readValue(payload, PullRequestEvent.class);
        } catch (JacksonException ex) {
            return ResponseEntity.badRequest().body("payload is not a pull_request event");
        }
        if (e.pullRequest() == null || e.repository() == null || e.repository().owner() == null) {
            return ResponseEntity.badRequest().body("payload is missing the pull request or repository");
        }
        if (!REVIEW_ACTIONS.contains(e.action())) {
            return ResponseEntity.ok("ignored: action " + e.action());
        }
        if (e.pullRequest().draft()) {
            return ResponseEntity.ok("ignored: draft pull request");
        }

        String owner = e.repository().owner().login();
        String repo = e.repository().name();
        int pr = e.pullRequest().number();
        if (!policy.isAllowed(owner)) {
            log.info("Webhook: ignoring {}/{}#{}: account {} is not in review.allowed-accounts", owner, repo, pr, owner);
            return ResponseEntity.ok("ignored: account not allowed");
        }
        if (e.installation() != null && e.installation().id() != null) {
            auth.rememberInstallation(owner, repo, e.installation().id());
        }
        boolean started = jobRunner.submit(owner, repo, pr);
        log.info("Webhook: {} on {}/{}#{} -> review {}", e.action(), owner, repo, pr,
                started ? "queued" : "will re-run after the current one");
        return ResponseEntity.accepted().body(started ? "review queued" : "review already running; will re-run");
    }

    private ResponseEntity<String> handleInstallation(byte[] payload) {
        InstallationEvent e;
        try {
            e = jsonMapper.readValue(payload, InstallationEvent.class);
        } catch (JacksonException ex) {
            return ResponseEntity.badRequest().body("payload is not an installation event");
        }
        String account = e.installation() == null || e.installation().account() == null
                ? "?" : e.installation().account().login();
        log.info("GitHub App {} by {}", e.action(), account);
        if (("deleted".equals(e.action()) || "suspend".equals(e.action()))
                && e.installation() != null && e.installation().id() != null) {
            auth.forgetInstallation(e.installation().id());
        }
        return ResponseEntity.ok("installation " + e.action());
    }
}
