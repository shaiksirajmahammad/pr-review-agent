package com.siraj.pr_review_agent.github;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads GitHub's unified-diff patches. Line numbers are those of the new version of the file. */
public final class DiffParser {

    private static final Pattern HUNK_HEADER =
            Pattern.compile("^@@ -\\d+(?:,\\d+)? \\+(\\d+)(?:,\\d+)? @@.*$");

    private DiffParser() {
    }

    /** Line numbers of the lines this patch adds. Only these can get inline review comments. */
    public static Set<Integer> addedLines(String patch) {
        if (patch == null || patch.isBlank()) {
            return Set.of();
        }

        Set<Integer> added = new LinkedHashSet<>();
        int nextLine = -1;

        for (String line : patch.lines().toList()) {
            Matcher header = HUNK_HEADER.matcher(line);

            if (header.matches()) {
                nextLine = Integer.parseInt(header.group(1));
            } else if (nextLine >= 0 && line.startsWith("+")) {
                added.add(nextLine);
                nextLine++;
            } else if (nextLine >= 0 && line.startsWith(" ")) {
                nextLine++;
            }
        }

        return added;
    }

    /**
     * Returns the patch with every added line prefixed by its line number, e.g.
     * {@code L12: +    return email;}. The model then quotes real line numbers
     * instead of counting them itself.
     */
    public static String annotate(String patch) {
        if (patch == null || patch.isBlank()) {
            return "";
        }

        StringBuilder out = new StringBuilder(patch.length() + patch.length() / 8);
        int nextLine = -1;

        for (String line : patch.lines().toList()) {
            Matcher header = HUNK_HEADER.matcher(line);

            if (header.matches()) {
                nextLine = Integer.parseInt(header.group(1));
                out.append(line);
            } else if (nextLine >= 0 && line.startsWith("+")) {
                out.append('L').append(nextLine).append(": ").append(line);
                nextLine++;
            } else {
                if (nextLine >= 0 && line.startsWith(" ")) {
                    nextLine++;
                }
                out.append(line);
            }
            out.append('\n');
        }
        return out.toString();
    }
}
