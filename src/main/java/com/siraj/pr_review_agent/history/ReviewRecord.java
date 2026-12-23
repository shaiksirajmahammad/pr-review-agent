package com.siraj.pr_review_agent.history;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import jakarta.persistence.CascadeType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;

/** One review run, saved so history and daily limits survive restarts. */
@Entity
@Table(name = "review", indexes = {
        @Index(name = "idx_review_created", columnList = "created_at"),
        @Index(name = "idx_review_owner_created", columnList = "owner, created_at")})
public class ReviewRecord {

    /** What started the review. */
    public enum Trigger { MANUAL, WEBHOOK }

    /** Status values stored in {@link #status}. */
    public static final String POSTED = "posted";
    public static final String PREVIEW = "preview";
    public static final String NOT_REVIEWED = "not reviewed";
    public static final String FAILED = "failed";
    public static final String LIMIT_REACHED = "limit reached";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_type", nullable = false, length = 16)
    private Trigger trigger;

    @Column(name = "requested_by", length = 100)
    private String requestedBy;

    @Column(nullable = false, length = 100)
    private String owner;

    @Column(nullable = false, length = 100)
    private String repo;

    @Column(nullable = false)
    private int pr;

    @Column(name = "commit_sha", length = 40)
    private String commitSha;

    @Column(nullable = false, length = 32)
    private String status;

    /** The review summary, or the error / reason when nothing was reviewed. */
    @Column(length = 100_000)
    private String summary;

    private int filesReviewed;
    private int filesSkipped;
    private int modelCalls;
    private long totalTokens;
    private long durationMillis;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "review_id")
    @OrderColumn(name = "sort_order")
    private List<FindingRecord> findings = new ArrayList<>();

    @ElementCollection
    @CollectionTable(name = "review_skipped_file", joinColumns = @JoinColumn(name = "review_id"))
    @OrderColumn(name = "sort_order")
    private List<SkippedEntry> skippedFiles = new ArrayList<>();

    protected ReviewRecord() {
        // for JPA
    }

    public ReviewRecord(Instant createdAt, Trigger trigger, String requestedBy,
                        String owner, String repo, int pr, String status) {
        this.createdAt = createdAt;
        this.trigger = trigger;
        this.requestedBy = requestedBy;
        this.owner = owner;
        this.repo = repo;
        this.pr = pr;
        this.status = status;
    }

    void setResult(String commitSha, String summary, int filesReviewed, int filesSkipped,
                   int modelCalls, long totalTokens, long durationMillis) {
        this.commitSha = commitSha;
        this.summary = summary;
        this.filesReviewed = filesReviewed;
        this.filesSkipped = filesSkipped;
        this.modelCalls = modelCalls;
        this.totalTokens = totalTokens;
        this.durationMillis = durationMillis;
    }

    public Long getId() { return id; }
    public Instant getCreatedAt() { return createdAt; }
    public Trigger getTrigger() { return trigger; }
    public String getRequestedBy() { return requestedBy; }
    public String getOwner() { return owner; }
    public String getRepo() { return repo; }
    public int getPr() { return pr; }
    public String getCommitSha() { return commitSha; }
    public String getStatus() { return status; }
    public String getSummary() { return summary; }
    public int getFilesReviewed() { return filesReviewed; }
    public int getFilesSkipped() { return filesSkipped; }
    public int getModelCalls() { return modelCalls; }
    public long getTotalTokens() { return totalTokens; }
    public long getDurationMillis() { return durationMillis; }
    public List<FindingRecord> getFindings() { return findings; }
    public List<SkippedEntry> getSkippedFiles() { return skippedFiles; }
}
