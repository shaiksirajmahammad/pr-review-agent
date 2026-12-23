package com.siraj.pr_review_agent.history;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.siraj.pr_review_agent.history.ReviewRecord.Trigger;
import com.siraj.pr_review_agent.review.ReviewOutcome;
import com.siraj.pr_review_agent.review.SkippedFile;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Saves every review run and reads the history back for the UI and the daily limit. */
@Service
public class ReviewHistory implements DailyUsage {

    static final int MAX_PAGE = 200;

    /** One row of the history table. */
    public record ReviewSummary(long id, Instant createdAt, String trigger, String requestedBy,
                                String owner, String repo, int pr, String commitSha, String status,
                                int findings, int critical, int major, int minor,
                                long totalTokens, long durationMillis) {
    }

    /** A saved review with all its details, shaped like {@link ReviewOutcome} for the UI. */
    public record ReviewDetail(ReviewSummary info, String summary, List<Finding> findings,
                               List<SkippedFile> skippedFiles, int filesReviewed, int filesSkipped,
                               int modelCalls) {
    }

    public record Finding(String file, Integer line, String severity, String message,
                          String suggestion, String placement) {
    }

    private final ReviewRecordRepository repository;
    private final Clock clock;

    @Autowired
    public ReviewHistory(ReviewRecordRepository repository) {
        this(repository, Clock.systemUTC());
    }

    ReviewHistory(ReviewRecordRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional
    public long recordOutcome(Trigger trigger, String requestedBy, String owner, String repo, int pr,
                              ReviewOutcome outcome) {
        String status = !outcome.reviewed() ? ReviewRecord.NOT_REVIEWED
                : outcome.posted() ? ReviewRecord.POSTED : ReviewRecord.PREVIEW;
        ReviewRecord record = new ReviewRecord(clock.instant(), trigger, requestedBy, owner, repo, pr, status);
        ReviewOutcome.Stats s = outcome.stats();
        record.setResult(outcome.commitSha(), outcome.summary(), s.filesReviewed(), s.filesSkipped(),
                s.modelCalls(), s.totalTokens(), s.durationMillis());
        for (ReviewOutcome.ReviewedFinding f : outcome.findings()) {
            record.getFindings().add(new FindingRecord(f.file(), f.line(), f.severity().name(),
                    f.message(), f.suggestion(), f.placement().name()));
        }
        for (SkippedFile skipped : outcome.skippedFiles()) {
            record.getSkippedFiles().add(new SkippedEntry(skipped.filename(), skipped.reason()));
        }
        return repository.save(record).getId();
    }

    @Transactional
    public long recordFailure(Trigger trigger, String requestedBy, String owner, String repo, int pr,
                              String error, long durationMillis) {
        ReviewRecord record = new ReviewRecord(clock.instant(), trigger, requestedBy, owner, repo, pr,
                ReviewRecord.FAILED);
        record.setResult(null, error, 0, 0, 0, 0, durationMillis);
        return repository.save(record).getId();
    }

    @Transactional
    public long recordLimitReached(String owner, String repo, int pr, String detail) {
        ReviewRecord record = new ReviewRecord(clock.instant(), Trigger.WEBHOOK, "webhook", owner, repo, pr,
                ReviewRecord.LIMIT_REACHED);
        record.setResult(null, detail, 0, 0, 0, 0, 0);
        return repository.save(record).getId();
    }

    @Transactional(readOnly = true)
    public List<ReviewSummary> recent(String owner, String repo, int limit) {
        PageRequest page = PageRequest.of(0, Math.max(1, Math.min(limit, MAX_PAGE)));
        List<ReviewRecord> records = owner != null && !owner.isBlank() && repo != null && !repo.isBlank()
                ? repository.findByOwnerIgnoreCaseAndRepoIgnoreCaseOrderByCreatedAtDescIdDesc(owner, repo, page)
                : repository.findAllByOrderByCreatedAtDescIdDesc(page);
        return records.stream().map(ReviewHistory::summarise).toList();
    }

    @Transactional(readOnly = true)
    public Optional<ReviewDetail> find(long id) {
        return repository.findById(id).map(r -> new ReviewDetail(
                summarise(r),
                r.getSummary(),
                r.getFindings().stream().map(f -> new Finding(f.getFile(), f.getLine(), f.getSeverity(),
                        f.getMessage(), f.getSuggestion(), f.getPlacement())).toList(),
                r.getSkippedFiles().stream().map(s -> new SkippedFile(s.getFilename(), s.getReason())).toList(),
                r.getFilesReviewed(), r.getFilesSkipped(), r.getModelCalls()));
    }

    @Override
    @Transactional(readOnly = true)
    public int automaticReviewsSince(String account, Instant since) {
        return (int) repository.countByTriggerAndOwnerIgnoreCaseAndStatusNotAndCreatedAtGreaterThanEqual(
                Trigger.WEBHOOK, account, ReviewRecord.LIMIT_REACHED, since);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean limitNoticeSince(String account, Instant since) {
        return repository.existsByOwnerIgnoreCaseAndStatusAndCreatedAtGreaterThanEqual(
                account, ReviewRecord.LIMIT_REACHED, since);
    }

    private static ReviewSummary summarise(ReviewRecord r) {
        int critical = 0, major = 0, minor = 0;
        for (FindingRecord f : r.getFindings()) {
            switch (f.getSeverity()) {
                case "CRITICAL" -> critical++;
                case "MAJOR" -> major++;
                default -> minor++;
            }
        }
        return new ReviewSummary(r.getId(), r.getCreatedAt(), r.getTrigger().name(), r.getRequestedBy(),
                r.getOwner(), r.getRepo(), r.getPr(), r.getCommitSha(), r.getStatus(),
                r.getFindings().size(), critical, major, minor, r.getTotalTokens(), r.getDurationMillis());
    }
}
