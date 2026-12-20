package com.siraj.pr_review_agent.webhook;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.siraj.pr_review_agent.review.ReviewOutcome;
import com.siraj.pr_review_agent.review.ReviewService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ReviewJobRunnerTest {

    private static ReviewOutcome outcome() {
        return new ReviewOutcome("a".repeat(40), true, true, "ok", List.of(), List.of(),
                new ReviewOutcome.Stats(1, 0, 1, 10, 5));
    }

    @Test
    void newCommitsDuringAReviewTriggerExactlyOneMoreRun() throws Exception {
        ReviewService service = mock(ReviewService.class);
        CountDownLatch firstRunStarted = new CountDownLatch(1);
        CountDownLatch releaseFirstRun = new CountDownLatch(1);
        AtomicInteger runs = new AtomicInteger();

        when(service.review("octo", "demo", 7, true)).thenAnswer(inv -> {
            if (runs.incrementAndGet() == 1) {
                firstRunStarted.countDown();
                releaseFirstRun.await(5, TimeUnit.SECONDS);
            }
            return outcome();
        });

        ExecutorService executor = Executors.newSingleThreadExecutor();
        ReviewJobRunner runner = new ReviewJobRunner(service, executor);

        assertTrue(runner.submit("octo", "demo", 7));
        assertTrue(firstRunStarted.await(5, TimeUnit.SECONDS));
        assertFalse(runner.submit("octo", "demo", 7));   // two pushes while running...
        assertFalse(runner.submit("octo", "demo", 7));
        releaseFirstRun.countDown();

        executor.shutdown();
        assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        assertEquals(2, runs.get());                      // ...cause one extra run, not two
        assertEquals(2, runner.jobs().finished().size());
        assertTrue(runner.jobs().running().isEmpty());
    }

    @Test
    void failedReviewIsRecorded() throws Exception {
        ReviewService service = mock(ReviewService.class);
        when(service.review("octo", "demo", 7, true)).thenThrow(new IllegalStateException("boom"));
        ExecutorService executor = Executors.newSingleThreadExecutor();
        ReviewJobRunner runner = new ReviewJobRunner(service, executor);

        runner.submit("octo", "demo", 7);
        executor.shutdown();
        assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));

        ReviewJobRunner.JobRecord job = runner.jobs().finished().getFirst();
        assertEquals("failed", job.status());
        assertEquals("boom", job.detail());
    }
}
