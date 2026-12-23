package com.siraj.pr_review_agent.history;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** A file that a saved review skipped, and why. */
@Embeddable
public class SkippedEntry {

    @Column(length = 500)
    private String filename;

    @Column(length = 300)
    private String reason;

    protected SkippedEntry() {
        // for JPA
    }

    public SkippedEntry(String filename, String reason) {
        this.filename = filename;
        this.reason = reason;
    }

    public String getFilename() { return filename; }
    public String getReason() { return reason; }
}
