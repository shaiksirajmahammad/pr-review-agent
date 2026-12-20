package com.siraj.pr_review_agent.github;

import java.util.Set;
import java.util.LinkedHashSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class DiffParser {
    private static final Pattern HUNK_HEADER =
            Pattern.compile("^@@ -\\d+(?:,\\d+)? \\+(\\d+)(?:,\\d+)? @@.*$");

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
}