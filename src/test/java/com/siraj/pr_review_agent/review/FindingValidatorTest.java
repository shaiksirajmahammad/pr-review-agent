package com.siraj.pr_review_agent.review;

import java.util.List;

import com.siraj.pr_review_agent.github.ChangedFile;
import com.siraj.pr_review_agent.review.ReviewReport.Finding;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FindingValidatorTest {

    // Adds lines 2 and 3 of src/App.java.
    private static final List<ChangedFile> FILES = List.of(new ChangedFile("src/App.java", "modified",
            String.join("\n", "@@ -1,2 +1,4 @@", " a", "+b", "+c", " d")));

    private static Finding finding(String file, Integer line) {
        return new Finding(file, line, "major", "problem", "fix");
    }

    @Test
    void findingOnAddedLineIsInline() {
        FindingValidator.Split split = FindingValidator.split(List.of(finding("src/App.java", 3)), FILES);

        assertEquals(1, split.inline().size());
        assertEquals(0, split.general().size());
    }

    @Test
    void wrongLineUnknownFileAndMissingLineGoToSummary() {
        FindingValidator.Split split = FindingValidator.split(List.of(
                finding("src/App.java", 1),        // context line, not added
                finding("src/App.java", 99),       // outside the diff
                finding("src/Other.java", 2),      // not in this PR
                finding("src/App.java", null),     // no line given
                finding(null, 2)), FILES);

        assertEquals(0, split.inline().size());
        assertEquals(5, split.general().size());
    }

    @Test
    void normalisesPathsTheModelWritesDifferently() {
        FindingValidator.Split split = FindingValidator.split(List.of(
                finding("/src/App.java", 2),
                finding("./src/App.java", 2),
                finding("b/src/App.java", 3),
                finding("src\\App.java", 3)), FILES);

        assertEquals(4, split.inline().size());
        split.inline().forEach(f -> assertEquals("src/App.java", f.file()));
    }
}
