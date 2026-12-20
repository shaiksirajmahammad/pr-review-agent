package com.siraj.pr_review_agent.review;

import java.util.List;

/**
 * What the model returns for one batch of files. Spring AI turns the model's JSON
 * reply into this record (structured output).
 */
public record ReviewReport(String summary, List<Finding> findings) {

    /**
     * One problem the model found.
     *
     * @param file       path of the file, as given in the diff header
     * @param line       number from an "Lnn:" label of an added line; null if it has none
     * @param severity   critical, major or minor
     * @param message    what is wrong and why
     * @param suggestion how to fix it
     */
    public record Finding(String file, Integer line, String severity,
                          String message, String suggestion) {
    }

    public List<Finding> findingsOrEmpty() {
        return findings == null ? List.of() : findings;
    }
}
