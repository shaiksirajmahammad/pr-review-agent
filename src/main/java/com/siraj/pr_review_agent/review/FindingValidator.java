package com.siraj.pr_review_agent.review;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.siraj.pr_review_agent.github.ChangedFile;
import com.siraj.pr_review_agent.github.DiffParser;
import com.siraj.pr_review_agent.review.ReviewReport.Finding;

/**
 * Checks the model's findings against the real diff. GitHub only accepts inline comments
 * on lines that are part of the diff, and this also catches made-up file names and lines.
 */
public final class FindingValidator {

    /**
     * @param inline  findings on a line this PR added; file paths normalised to the diff's
     * @param general findings without a valid line; they go in the summary
     */
    public record Split(List<Finding> inline, List<Finding> general) {
    }

    private FindingValidator() {
    }

    public static Split split(List<Finding> findings, List<ChangedFile> files) {
        Map<String, Set<Integer>> addedLinesByFile = new HashMap<>();
        for (ChangedFile file : files) {
            addedLinesByFile.put(file.filename(), DiffParser.addedLines(file.patch()));
        }

        List<Finding> inline = new ArrayList<>();
        List<Finding> general = new ArrayList<>();

        for (Finding finding : findings) {
            String path = normalise(finding.file());
            // Models sometimes copy the "a/" or "b/" prefix from git diff headers.
            if (path != null && !addedLinesByFile.containsKey(path)
                    && (path.startsWith("a/") || path.startsWith("b/"))) {
                path = path.substring(2);
            }
            Set<Integer> added = path == null ? null : addedLinesByFile.get(path);

            if (added != null && finding.line() != null && added.contains(finding.line())) {
                inline.add(new Finding(path, finding.line(), finding.severity(),
                        finding.message(), finding.suggestion()));
            } else {
                general.add(finding);
            }
        }
        return new Split(List.copyOf(inline), List.copyOf(general));
    }

    static String normalise(String path) {
        if (path == null || path.isBlank()) {
            return null;
        }
        String p = path.trim().replace('\\', '/');
        while (p.startsWith("./") || p.startsWith("/")) {
            p = p.startsWith("./") ? p.substring(2) : p.substring(1);
        }
        return p;
    }
}
