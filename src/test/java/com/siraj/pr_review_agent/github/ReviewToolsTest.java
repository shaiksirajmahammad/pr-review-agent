package com.siraj.pr_review_agent.github;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReviewToolsTest {

    @Test
    void keepsSmallPatchesAndFilesWithoutPatch() {
        List<ChangedFile> files = List.of(
                new ChangedFile("A.java", "+small"),
                new ChangedFile("image.png", null));

        List<ChangedFile> limited = ReviewTools.limitPatchSizes(files);

        assertEquals("+small", limited.get(0).patch());
        assertNull(limited.get(1).patch());
    }

    @Test
    void omitsPatchThatIsTooLarge() {
        String huge = "+".repeat(ReviewTools.MAX_PATCH_CHARS_PER_FILE + 1);

        List<ChangedFile> limited = ReviewTools.limitPatchSizes(List.of(new ChangedFile("Big.java", huge)));

        assertEquals("Big.java", limited.get(0).filename());
        assertTrue(limited.get(0).patch().startsWith("[patch omitted"));
    }

    @Test
    void omitsPatchesOnceTotalLimitIsReached() {
        String patch = "+".repeat(ReviewTools.MAX_PATCH_CHARS_PER_FILE);
        int fitting = ReviewTools.MAX_TOTAL_PATCH_CHARS / patch.length();
        List<ChangedFile> files = new java.util.ArrayList<>();
        for (int i = 0; i <= fitting; i++) {
            files.add(new ChangedFile("F" + i + ".java", patch));
        }

        List<ChangedFile> limited = ReviewTools.limitPatchSizes(files);

        assertEquals(patch, limited.get(fitting - 1).patch());
        assertTrue(limited.get(fitting).patch().startsWith("[patch omitted"));
    }
}
