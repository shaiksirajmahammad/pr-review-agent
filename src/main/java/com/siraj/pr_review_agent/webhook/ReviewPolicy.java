package com.siraj.pr_review_agent.webhook;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import com.siraj.pr_review_agent.history.DailyUsage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Keeps the AI bill under control when other people install the app:
 * <ul>
 *   <li><b>Allowed accounts</b>: if set, only these users/organisations get automatic reviews.</li>
 *   <li><b>Daily limit</b>: at most N automatic reviews per account per day (UTC).</li>
 * </ul>
 * Reviews started from the dashboard are not limited. Today's count for an account is loaded
 * from the review history the first time it is needed, so limits survive restarts; after that
 * it is counted in memory, at the moment a review starts (so parallel reviews can't overshoot).
 */
@Component
public class ReviewPolicy {

    /** Result of asking for a review slot. */
    public enum Decision {
        ALLOWED,
        /** Limit just reached: tell the account once, so they know why reviews stopped. */
        LIMIT_REACHED_NOTIFY,
        LIMIT_REACHED
    }

    public record Usage(int dailyLimit, Set<String> allowedAccounts, Map<String, Integer> reviewsToday) {
    }

    private final int dailyLimit;
    private final Set<String> allowedAccounts;
    private final DailyUsage history;
    private final Clock clock;

    private LocalDate day;
    private final Map<String, Integer> counts = new HashMap<>();
    private final Set<String> notified = new HashSet<>();

    @Autowired
    public ReviewPolicy(@Value("${review.daily-limit:50}") int dailyLimit,
                        @Value("${review.allowed-accounts:}") String allowedAccounts,
                        DailyUsage history) {
        this(dailyLimit, allowedAccounts, history, Clock.systemUTC());
    }

    /** Without history (tests). */
    public ReviewPolicy(int dailyLimit, String allowedAccounts) {
        this(dailyLimit, allowedAccounts, DailyUsage.NONE, Clock.systemUTC());
    }

    ReviewPolicy(int dailyLimit, String allowedAccounts, DailyUsage history, Clock clock) {
        this.dailyLimit = dailyLimit;
        this.allowedAccounts = Arrays.stream(allowedAccounts.split(","))
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
        this.history = history;
        this.clock = clock;
        this.day = LocalDate.now(clock);
    }

    /** True if this account may get automatic reviews at all. */
    public boolean isAllowed(String account) {
        return allowedAccounts.isEmpty() || allowedAccounts.contains(normalise(account));
    }

    /** Takes one review from today's allowance for this account. A limit of 0 or less means unlimited. */
    public synchronized Decision tryAcquire(String account) {
        rollOverIfNewDay();
        String key = normalise(account);
        int used = counts.computeIfAbsent(key, k -> history.automaticReviewsSince(k, startOfToday()));
        if (dailyLimit > 0 && used >= dailyLimit) {
            boolean alreadyTold = notified.contains(key) || history.limitNoticeSince(key, startOfToday());
            notified.add(key);
            return alreadyTold ? Decision.LIMIT_REACHED : Decision.LIMIT_REACHED_NOTIFY;
        }
        counts.put(key, used + 1);
        return Decision.ALLOWED;
    }

    public int dailyLimit() {
        return dailyLimit;
    }

    public synchronized Usage usage() {
        rollOverIfNewDay();
        return new Usage(dailyLimit, allowedAccounts, new TreeMap<>(counts));
    }

    private Instant startOfToday() {
        return day.atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private void rollOverIfNewDay() {
        LocalDate today = LocalDate.now(clock);
        if (!today.equals(day)) {
            day = today;
            counts.clear();
            notified.clear();
        }
    }

    private static String normalise(String account) {
        return account == null ? "" : account.toLowerCase(Locale.ROOT);
    }
}
