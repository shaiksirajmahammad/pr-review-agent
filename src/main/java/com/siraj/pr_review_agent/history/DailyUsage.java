package com.siraj.pr_review_agent.history;

import java.time.Instant;

/** Where the daily limit reads how much an account already used (survives restarts). */
public interface DailyUsage {

    /** Automatic reviews (not counting skipped-because-of-limit) since the given moment. */
    int automaticReviewsSince(String account, Instant since);

    /** Whether the account was already told today that its limit is reached. */
    boolean limitNoticeSince(String account, Instant since);

    /** For tests and for running without a database. */
    DailyUsage NONE = new DailyUsage() {
        @Override
        public int automaticReviewsSince(String account, Instant since) {
            return 0;
        }

        @Override
        public boolean limitNoticeSince(String account, Instant since) {
            return false;
        }
    };
}
