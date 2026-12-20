package com.siraj.pr_review_agent.webhook;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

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
 */
@Component
public class ReviewJobRunner {

    private static final Logger log = LoggerFactory.getLogger(ReviewJobRunner.class);
    private static final int HISTORY_SIZE = 20;

    /** A finished background review. */
    public record JobRecord(String pullRequest, Instant finishedAt, long durationMillis,
                            String status, String detail) {
    }

    public record JobsView(List<String> running, List<JobRecord> finished) {
    }

    private final ReviewService reviewService;
    private final ExecutorService executor;
    /** Pull requests being reviewed; the value is true when another run has been requested. */
    private final ConcurrentHashMap<String, Boolean> active = new ConcurrentHashMap<>();
    private final Deque<JobRecord> history = new ConcurrentLinkedDeque<>();

    @Autowired
    public ReviewJobRunner(ReviewService reviewService,
                           @Value("${review.max-concurrent:2}") int maxConcurrent) {
        this(reviewService, Executors.newFixedThreadPool(Math.max(1, maxConcurrent)));
    }

    ReviewJobRunner(ReviewService reviewService, ExecutorService executor) {
        this.reviewService = reviewService;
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
        try {
            ReviewOutcome outcome = reviewService.review(owner, repo, pr, true);
            String status = !outcome.reviewed() ? "skipped" : "posted";
            String detail = outcome.reviewed()
                    ? outcome.findings().size() + " findings on commit " + outcome.commitSha().substring(0, 7)
                    : outcome.summary();
            record(key, started, status, detail);
        } catch (RuntimeException e) {
            log.error("Background review of {} failed", key, e);
            record(key, started, "failed", e.getMessage());
        }
    }

    private void record(String key, long started, String status, String detail) {
        history.addFirst(new JobRecord(key, Instant.now(), System.currentTimeMillis() - started, status, detail));
        while (history.size() > HISTORY_SIZE) {
            history.pollLast();
        }
    }

    public JobsView jobs() {
        return new JobsView(List.copyOf(active.keySet()), new ArrayList<>(history));
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
    }
}
