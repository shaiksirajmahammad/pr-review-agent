package com.siraj.pr_review_agent.review;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class RepoConfigLoaderTest {

    @Test
    void readsAllSettings() {
        RepoConfig config = RepoConfigLoader.parse("""
                enabled: true
                minSeverity: major
                ignore:
                  - docs/**
                  - "**/*.generated.java"
                instructions: |
                  We use Optional instead of returning null.
                """);

        assertEquals(new RepoConfig(true, List.of("docs/**", "**/*.generated.java"), Severity.MAJOR,
                "We use Optional instead of returning null."), config);
    }

    @Test
    void canTurnReviewsOff() {
        assertFalse(RepoConfigLoader.parse("enabled: false").enabled());
    }

    @Test
    void emptyOrInvalidFileFallsBackToDefaults() {
        assertEquals(RepoConfig.defaults(), RepoConfigLoader.parse(""));
        assertEquals(RepoConfig.defaults(), RepoConfigLoader.parse("just some text"));
        assertEquals(RepoConfig.defaults(), RepoConfigLoader.parse("ignore: [unclosed"));
    }

    @Test
    void refusesUnsafeYamlTags() {
        // SafeConstructor must not instantiate arbitrary Java classes from the file.
        assertEquals(RepoConfig.defaults(),
                RepoConfigLoader.parse("!!java.net.URL [\"http://example.com\"]"));
    }
}
