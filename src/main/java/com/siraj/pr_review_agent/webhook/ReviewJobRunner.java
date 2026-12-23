package com.siraj.pr_review_agent.webhook;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import com.siraj.pr_review_agent.github.GitHubAuth;
import com.siraj.pr_review_agent.github.GitHubClient;
import com.siraj.pr_review_agent.history.ReviewHistory;
import com.siraj.pr_review_agent.history.ReviewRecord.Trigger;
import com.siraj.pr_review_agent.review.ReviewOutcome;
import com.siraj.pr_review_agent.review.ReviewService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Runs webhook-triggered reviews in the background. GitHub expects a webhook reply within
 * 10 seconds, but a review takes longer, so the webhook only queues the work here.
 * <p>
 * One pull request is never reviewed twice at the same time: if new commits arrive while a
 * review is running, one more review runs afterwards, on the latest code.
 * <p>
 * Every run (including failures and runs skipped by the daily limit) is saved in the history.
 */
@Component
public class ReviewJobRunner {

    private static final Logger log = LoggerFactory.getLogger(ReviewJobRunner.class);

    /** What is going on right now; finished reviews are in the history. */
    public record JobsView(String gitHubAuth, ReviewPolicy.Usage usage, List<String> running) {
    }

    private final ReviewService reviewService;
    private final ReviewPolicy policy;
    private final GitHubClient gitHub;
    private final GitHubAuth auth;
    private final ReviewHistory history;
    private final ExecutorService executor;
    /** Pull requests being reviewed; the value is true when another run has been requested. */
    private final ConcurrentHashMap<String, Boolean> active = new ConcurrentHashMap<>();

    @Autowired
    public ReviewJobRunner(ReviewService reviewService, ReviewPolicy policy, GitHubClient gitHub,
                           GitHubAuth auth, ReviewHistory history,
                           @Value("${review.max-concurrent:2}") int maxConcurrent) {
        this(reviewService, policy, gitHub, auth, history, Executors.newFixedThreadPool(Math.max(1, maxConcurrent)));
    }

    ReviewJobRunner(ReviewService reviewService, ReviewPolicy policy, GitHubClient gitHub,
                    GitHubAuth auth, ReviewHistory history, ExecutorService executor) {
        this.reviewService = reviewService;
        this.policy = policy;
        this.gitHub = gitHub;
        this.auth = auth;
        this.history = history;
        this.executor = executor;
    }

    /** Queues a review. Returns false if one is already running (it will run again afterwards). */
    public boolean submit(String owner, String repo, int pr) {
        String key = owner + "/" + repo + "#" + pr;
        if (active.putIfAbsent(key, false) != null) {
            active.put(key, true);
            log.info("Review of {} already running; it will run again for the newest commit", key);
            return false;
        }
        try {
            executor.execute(() -> runUntilUpToDate(owner, repo, pr, key));
        } catch (RejectedExecutionException e) {
            active.remove(key);
            throw e;
        }
        return true;
    }

    private void runUntilUpToDate(String owner, String repo, int pr, String key) {
        while (true) {
            runOnce(owner, repo, pr, key);
            if (active.replace(key, true, false)) {
                continue;                       // new commits arrived meanwhile: review again
            }
            if (active.remove(key, false)) {
                return;                         // up to date
            }
        }
    }

    private void runOnce(String owner, String repo, int pr, String key) {
        long started = System.currentTimeMillis();
        ReviewPolicy.Decision decision = policy.tryAcquire(owner);
        if (decision != ReviewPolicy.Decision.ALLOWED) {
            log.warn("Daily review limit ({}) reached for {}; skipping {}", policy.dailyLimit(), owner, key);
            if (decision == ReviewPolicy.Decision.LIMIT_REACHED_NOTIFY) {
                notifyLimitReached(owner, repo, pr);
            }
            save(() -> history.recordLimitReached(owner, repo, pr,
                    "Daily limit of " + policy.dailyLimit() + " automatic reviews for " + owner + " reached."));
            return;
        }
        try {
            ReviewOutcome outcome = reviewService.review(owner, repo, pr, true);
            save(() -> history.recordOutcome(Trigger.WEBHOOK, "webhook", owner, repo, pr, outcome));
        } catch (RuntimeException e) {
            log.error("Background review of {} failed", key, e);
            long duration = System.currentTimeMillis() - started;
            save(() -> history.recordFailure(Trigger.WEBHOOK, "webhook", owner, repo, pr,
                    String.valueOf(e.getMessage()), duration));
        }
    }

    /** History is best-effort: a database problem must not break the review itself. */
    private void save(Runnable write) {
        try {
            write.run();
        } catch (RuntimeException e) {
            log.error("Could not save the review in the history", e);
        }
    }

    private void notifyLimitReached(String owner, String repo, int pr) {
        try {
            gitHub.postIssueComment(owner, repo, pr, "🤖 **AI code review paused:** the daily limit of "
                    + policy.dailyLimit() + " automatic reviews for **" + owner + "** has been reached. "
                    + "Reviews resume tomorrow (UTC). This notice is posted once per day.\n\n"
                    + "<!-- pr-review-agent -->");
        } catch (RuntimeException e) {
            log.warn("Could not post the limit notice on {}/{}#{}: {}", owner, repo, pr, e.getMessage());
        }
    }

    public JobsView jobs() {
        return new JobsView(auth.mode(), policy.usage(), List.copyOf(active.keySet()));
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
    }
}
