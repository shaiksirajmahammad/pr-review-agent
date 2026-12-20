package com.siraj.pr_review_agent.review;

import java.util.ArrayList;
import java.util.List;

import com.siraj.pr_review_agent.github.ChangedFile;
import org.springframework.util.AntPathMatcher;

/** Decides which changed files are worth sending to the model. */
public final class FileFilter {

    /** Diffs longer than this are skipped so one huge file can't crowd out the rest. */
    static final int MAX_PATCH_CHARS = 20_000;

    /** Lock files, build output, minified and generated code: noise for a reviewer. */
    static final List<String> DEFAULT_IGNORES = List.of(
            "**/package-lock.json", "**/yarn.lock", "**/pnpm-lock.yaml", "**/*.lock", "**/go.sum",
            "**/*.min.js", "**/*.min.css", "**/*.map",
            "**/target/**", "**/build/**", "**/dist/**", "**/node_modules/**", "**/generated/**",
            "**/.mvn/wrapper/**", "**/mvnw", "**/mvnw.cmd", "**/gradlew", "**/gradlew.bat");

    private static final AntPathMatcher MATCHER = new AntPathMatcher();

    public record Selection(List<ChangedFile> reviewable, List<SkippedFile> skipped) {
    }

    private FileFilter() {
    }

    public static Selection select(List<ChangedFile> files, List<String> extraIgnores) {
        List<String> patterns = new ArrayList<>(DEFAULT_IGNORES);
        patterns.addAll(extraIgnores);

        List<ChangedFile> reviewable = new ArrayList<>();
        List<SkippedFile> skipped = new ArrayList<>();

        for (ChangedFile file : files) {
            String reason = skipReason(file, patterns);
            if (reason == null) {
                reviewable.add(file);
            } else {
                skipped.add(new SkippedFile(file.filename(), reason));
            }
        }
        return new Selection(List.copyOf(reviewable), List.copyOf(skipped));
    }

    private static String skipReason(ChangedFile file, List<String> patterns) {
        if (file.isRemoved()) {
            return "file deleted";
        }
        for (String pattern : patterns) {
            if (MATCHER.match(pattern, file.filename())) {
                return "ignored (" + pattern + ")";
            }
        }
        if (file.patch() == null || file.patch().isBlank()) {
            return "no diff from GitHub (binary or very large file)";
        }
        if (file.patch().length() > MAX_PATCH_CHARS) {
            return "diff too large (" + file.patch().length() + " characters)";
        }
        return null;
    }
}
