package com.siraj.pr_review_agent.history;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One finding of a saved review. */
@Entity
@Table(name = "review_finding")
public class FindingRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 500)
    private String file;

    private Integer line;

    @Column(nullable = false, length = 16)
    private String severity;

    @Column(length = 10_000)
    private String message;

    @Column(length = 20_000)
    private String suggestion;

    @Column(nullable = false, length = 32)
    private String placement;

    protected FindingRecord() {
        // for JPA
    }

    public FindingRecord(String file, Integer line, String severity, String message,
                         String suggestion, String placement) {
        this.file = file;
        this.line = line;
        this.severity = severity;
        this.message = message;
        this.suggestion = suggestion;
        this.placement = placement;
    }

    public String getFile() { return file; }
    public Integer getLine() { return line; }
    public String getSeverity() { return severity; }
    public String getMessage() { return message; }
    public String getSuggestion() { return suggestion; }
    public String getPlacement() { return placement; }
}
