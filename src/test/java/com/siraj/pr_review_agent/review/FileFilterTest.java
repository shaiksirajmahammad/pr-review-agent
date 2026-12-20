package com.siraj.pr_review_agent.review;

import java.util.List;

import com.siraj.pr_review_agent.github.ChangedFile;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileFilterTest {

    private static ChangedFile file(String name, String status, String patch) {
        return new ChangedFile(name, status, patch);
    }

    @Test
    void keepsNormalSourceFiles() {
        FileFilter.Selection s = FileFilter.select(
                List.of(file("src/main/java/App.java", "modified", "@@ -1 +1 @@\n+x")), List.of());

        assertEquals(1, s.reviewable().size());
        assertTrue(s.skipped().isEmpty());
    }

    @Test
    void skipsDeletedBinaryHugeAndDefaultIgnoredFiles() {
        FileFilter.Selection s = FileFilter.select(List.of(
                file("Old.java", "removed", "@@ -1 +0,0 @@\n-x"),
                file("logo.png", "added", null),
                file("Big.java", "modified", "+".repeat(FileFilter.MAX_PATCH_CHARS + 1)),
                file("package-lock.json", "modified", "+x"),
                file("web/yarn.lock", "modified", "+x"),
                file("mvnw", "modified", "+x"),
                file("target/classes/App.class", "added", "+x")), List.of());

        assertTrue(s.reviewable().isEmpty());
        assertEquals(7, s.skipped().size());
        assertEquals("file deleted", s.skipped().get(0).reason());
        assertTrue(s.skipped().get(1).reason().startsWith("no diff"));
        assertTrue(s.skipped().get(2).reason().startsWith("diff too large"));
    }

    @Test
    void appliesRepositoryIgnorePatterns() {
        FileFilter.Selection s = FileFilter.select(List.of(
                file("docs/guide.md", "modified", "+x"),
                file("src/App.java", "modified", "+x")), List.of("docs/**"));

        assertEquals(List.of("src/App.java"), s.reviewable().stream().map(ChangedFile::filename).toList());
        assertEquals("ignored (docs/**)", s.skipped().getFirst().reason());
    }
}
