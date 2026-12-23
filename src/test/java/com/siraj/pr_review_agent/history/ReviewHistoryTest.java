package com.siraj.pr_review_agent.history;

import java.time.Instant;
import java.util.List;

import com.siraj.pr_review_agent.history.ReviewRecord.Trigger;
import com.siraj.pr_review_agent.review.ReviewOutcome;
import com.siraj.pr_review_agent.review.ReviewOutcome.Placement;
import com.siraj.pr_review_agent.review.ReviewOutcome.ReviewedFinding;
import com.siraj.pr_review_agent.review.Severity;
import com.siraj.pr_review_agent.review.SkippedFile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Against a real (in-memory H2) database. */
@SpringBootTest
class ReviewHistoryTest {

    @Autowired
    ReviewHistory history;
    @Autowired
    ReviewRecordRepository repository;

    @BeforeEach
    void clean() {
        repository.deleteAll();
    }

    private static ReviewOutcome outcome(boolean posted) {
        return new ReviewOutcome("c".repeat(40), true, posted, "Adds a service.",
                List.of(new ReviewedFinding("A.java", 3, Severity.CRITICAL, "SQL injection", "Use ?", Placement.INLINE),
                        new ReviewedFinding("A.java", null, Severity.MINOR, "Naming", null, Placement.SUMMARY)),
                List.of(new SkippedFile("package-lock.json", "ignored")),
                new ReviewOutcome.Stats(2, 1, 1, 1234, 5678));
    }

    @Test
    void savesAndReadsBackAWholeReview() {
        long id = history.recordOutcome(Trigger.MANUAL, "alice", "octo", "demo", 7, outcome(true));

        ReviewHistory.ReviewDetail detail = history.find(id).orElseThrow();

        assertEquals("posted", detail.info().status());
        assertEquals("alice", detail.info().requestedBy());
        assertEquals(1, detail.info().critical());
        assertEquals(1, detail.info().minor());
        assertEquals("Adds a service.", detail.summary());
        assertEquals("SQL injection", detail.findings().get(0).message());
        assertEquals("INLINE", detail.findings().get(0).placement());
        assertEquals(List.of(new SkippedFile("package-lock.json", "ignored")), detail.skippedFiles());
        assertEquals(1234, detail.info().totalTokens());
    }

    @Test
    void listsNewestFirstAndFiltersByRepository() {
        history.recordOutcome(Trigger.MANUAL, "alice", "octo", "demo", 1, outcome(false));
        history.recordFailure(Trigger.WEBHOOK, "webhook", "octo", "other", 2, "boom", 10);
        history.recordOutcome(Trigger.WEBHOOK, "webhook", "octo", "demo", 3, outcome(true));

        List<ReviewHistory.ReviewSummary> all = history.recent(null, null, 50);
        assertEquals(List.of(3, 2, 1), all.stream().map(ReviewHistory.ReviewSummary::pr).toList());
        assertEquals("failed", all.get(1).status());
        assertEquals("preview", all.get(2).status());

        assertEquals(List.of(3, 1), history.recent("OCTO", "Demo", 50).stream()
                .map(ReviewHistory.ReviewSummary::pr).toList());
    }

    @Test
    void countsTodaysAutomaticReviewsForTheDailyLimit() {
        Instant startOfDay = Instant.now().minusSeconds(60);
        history.recordOutcome(Trigger.WEBHOOK, "webhook", "octo", "demo", 1, outcome(true));
        history.recordFailure(Trigger.WEBHOOK, "webhook", "Octo", "demo", 2, "boom", 1);
        history.recordOutcome(Trigger.MANUAL, "alice", "octo", "demo", 3, outcome(true));   // dashboard: not counted
        history.recordLimitReached("octo", "demo", 4, "limit");                            // skipped: not counted

        assertEquals(2, history.automaticReviewsSince("octo", startOfDay));
        assertTrue(history.limitNoticeSince("octo", startOfDay));
        assertFalse(history.limitNoticeSince("someone-else", startOfDay));
    }
}
