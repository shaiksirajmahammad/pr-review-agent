package com.siraj.pr_review_agent.webhook;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.siraj.pr_review_agent.github.GitHubAuth;
import com.siraj.pr_review_agent.github.GitHubClient;
import com.siraj.pr_review_agent.history.ReviewHistory;
import com.siraj.pr_review_agent.history.ReviewRecord.Trigger;
import com.siraj.pr_review_agent.review.ReviewOutcome;
import com.siraj.pr_review_agent.review.ReviewService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReviewJobRunnerTest {

    private static ReviewOutcome outcome() {
        return new ReviewOutcome("a".repeat(40), true, true, "ok", List.of(), List.of(),
                new ReviewOutcome.Stats(1, 0, 1, 10, 5));
    }

    private static ReviewJobRunner runner(ReviewService service, ReviewPolicy policy, GitHubClient gitHub,
                                          ReviewHistory history, ExecutorService executor) {
        return new ReviewJobRunner(service, policy, gitHub, GitHubAuth.personalToken(null), history, executor);
    }

    private static void finish(ExecutorService executor) throws InterruptedException {
        executor.shutdown();
        assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
    }

    @Test
    void newCommitsDuringAReviewTriggerExactlyOneMoreRun() throws Exception {
        ReviewService service = mock(ReviewService.class);
        ReviewHistory history = mock(ReviewHistory.class);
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
        ReviewJobRunner runner = runner(service, new ReviewPolicy(0, ""), mock(GitHubClient.class), history, executor);

        assertTrue(runner.submit("octo", "demo", 7));
        assertTrue(firstRunStarted.await(5, TimeUnit.SECONDS));
        assertEquals(List.of("octo/demo#7"), runner.jobs().running());
        assertFalse(runner.submit("octo", "demo", 7));   // two pushes while running...
        assertFalse(runner.submit("octo", "demo", 7));
        releaseFirstRun.countDown();
        finish(executor);

        assertEquals(2, runs.get());                      // ...cause one extra run, not two
        verify(history, times(2)).recordOutcome(eq(Trigger.WEBHOOK), eq("webhook"), eq("octo"), eq("demo"), eq(7), any());
        assertTrue(runner.jobs().running().isEmpty());
    }

    @Test
    void failedReviewIsSavedAsFailure() throws Exception {
        ReviewService service = mock(ReviewService.class);
        ReviewHistory history = mock(ReviewHistory.class);
        when(service.review("octo", "demo", 7, true)).thenThrow(new IllegalStateException("boom"));
        ExecutorService executor = Executors.newSingleThreadExecutor();

        runner(service, new ReviewPolicy(0, ""), mock(GitHubClient.class), history, executor).submit("octo", "demo", 7);
        finish(executor);

        verify(history).recordFailure(eq(Trigger.WEBHOOK), eq("webhook"), eq("octo"), eq("demo"), eq(7),
                eq("boom"), anyLong());
    }

    @Test
    void historyFailureDoesNotBreakTheRunner() throws Exception {
        ReviewService service = mock(ReviewService.class);
        ReviewHistory history = mock(ReviewHistory.class);
        when(service.review("octo", "demo", 7, true)).thenReturn(outcome());
        when(history.recordOutcome(any(), any(), any(), any(), any(Integer.class), any()))
                .thenThrow(new IllegalStateException("database down"));
        ExecutorService executor = Executors.newSingleThreadExecutor();
        ReviewJobRunner runner = runner(service, new ReviewPolicy(0, ""), mock(GitHubClient.class), history, executor);

        runner.submit("octo", "demo", 7);
        finish(executor);

        assertTrue(runner.jobs().running().isEmpty());   // the PR is not stuck as "running"
    }

    @Test
    void dailyLimitSkipsReviewsAndNotifiesOnce() throws Exception {
        ReviewService service = mock(ReviewService.class);
        ReviewHistory history = mock(ReviewHistory.class);
        when(service.review("octo", "demo", 7, true)).thenReturn(outcome());
        GitHubClient gitHub = mock(GitHubClient.class);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        ReviewJobRunner runner = runner(service, new ReviewPolicy(1, ""), gitHub, history, executor);

        for (int i = 0; i < 3; i++) {
            runner.submit("octo", "demo", 7);
            Thread.sleep(200);   // let each run finish so the next submit starts a new one
        }
        finish(executor);

        verify(service, times(1)).review("octo", "demo", 7, true);
        verify(gitHub, times(1)).postIssueComment(eq("octo"), eq("demo"), eq(7), anyString());
        verify(history, times(2)).recordLimitReached(eq("octo"), eq("demo"), eq(7), anyString());
    }
}
