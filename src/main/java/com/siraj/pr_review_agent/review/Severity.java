package com.siraj.pr_review_agent.review;

import java.util.Locale;

/** How serious a finding is. Declared from most to least serious. */
public enum Severity {
    CRITICAL, MAJOR, MINOR;

    /** Reads the model's wording leniently; anything unrecognised counts as minor. */
    public static Severity parse(String text) {
        if (text == null) {
            return MINOR;
        }
        return switch (text.trim().toUpperCase(Locale.ROOT)) {
            case "CRITICAL", "BLOCKER", "HIGH" -> CRITICAL;
            case "MAJOR", "MEDIUM", "IMPORTANT" -> MAJOR;
            default -> MINOR;
        };
    }

    public boolean isAtLeast(Severity minimum) {
        return ordinal() <= minimum.ordinal();
    }

    public String label() {
        return name().charAt(0) + name().substring(1).toLowerCase(Locale.ROOT);
    }
}
