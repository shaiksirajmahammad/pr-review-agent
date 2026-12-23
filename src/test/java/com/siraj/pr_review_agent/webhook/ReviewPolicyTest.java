package com.siraj.pr_review_agent.webhook;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import com.siraj.pr_review_agent.history.DailyUsage;
import org.junit.jupiter.api.Test;

import static com.siraj.pr_review_agent.webhook.ReviewPolicy.Decision.ALLOWED;
import static com.siraj.pr_review_agent.webhook.ReviewPolicy.Decision.LIMIT_REACHED;
import static com.siraj.pr_review_agent.webhook.ReviewPolicy.Decision.LIMIT_REACHED_NOTIFY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReviewPolicyTest {

    static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-12-20T23:00:00Z");
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @Test
    void limitsEachAccountPerDayAndNotifiesOnce() {
        ReviewPolicy policy = new ReviewPolicy(2, "", DailyUsage.NONE, new MutableClock());

        assertEquals(ALLOWED, policy.tryAcquire("octo"));
        assertEquals(ALLOWED, policy.tryAcquire("Octo"));          // same account, any case
        assertEquals(LIMIT_REACHED_NOTIFY, policy.tryAcquire("octo"));
        assertEquals(LIMIT_REACHED, policy.tryAcquire("octo"));
        assertEquals(ALLOWED, policy.tryAcquire("someone-else")); // separate allowance
        assertEquals(2, policy.usage().reviewsToday().get("octo"));
    }

    @Test
    void allowanceResetsAtMidnightUtc() {
        MutableClock clock = new MutableClock();
        ReviewPolicy policy = new ReviewPolicy(1, "", DailyUsage.NONE, clock);
        policy.tryAcquire("octo");
        assertEquals(LIMIT_REACHED_NOTIFY, policy.tryAcquire("octo"));

        clock.now = clock.now.plusSeconds(2 * 3600);                // next day

        assertEquals(ALLOWED, policy.tryAcquire("octo"));
    }

    @Test
    void zeroMeansUnlimited() {
        ReviewPolicy policy = new ReviewPolicy(0, "", DailyUsage.NONE, new MutableClock());
        for (int i = 0; i < 100; i++) {
            assertEquals(ALLOWED, policy.tryAcquire("octo"));
        }
    }

    @Test
    void allowListRestrictsAccounts() {
        ReviewPolicy open = new ReviewPolicy(0, "", DailyUsage.NONE, new MutableClock());
        ReviewPolicy restricted = new ReviewPolicy(0, " Octo , acme-corp ", DailyUsage.NONE, new MutableClock());

        assertTrue(open.isAllowed("anyone"));
        assertTrue(restricted.isAllowed("octo"));
        assertTrue(restricted.isAllowed("ACME-CORP"));
        assertFalse(restricted.isAllowed("stranger"));
    }

    @Test
    void todaysCountIsLoadedFromHistorySoLimitsSurviveRestarts() {
        DailyUsage history = new DailyUsage() {
            @Override public int automaticReviewsSince(String account, Instant since) {
                assertEquals(Instant.parse("2026-12-20T00:00:00Z"), since);   // start of today, UTC
                return "octo".equals(account) ? 2 : 0;
            }
            @Override public boolean limitNoticeSince(String account, Instant since) {
                return true;                                                   // notice already posted
            }
        };
        ReviewPolicy policy = new ReviewPolicy(2, "", history, new MutableClock());

        assertEquals(LIMIT_REACHED, policy.tryAcquire("octo"));       // used up before the restart
        assertEquals(ALLOWED, policy.tryAcquire("someone-else"));
    }
}
