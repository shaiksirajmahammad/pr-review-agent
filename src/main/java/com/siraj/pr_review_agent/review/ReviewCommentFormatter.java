package com.siraj.pr_review_agent.review;

import java.util.List;

import com.siraj.pr_review_agent.review.ReviewOutcome.Placement;
import com.siraj.pr_review_agent.review.ReviewOutcome.ReviewedFinding;

/** Turns findings into the Markdown that is posted on GitHub. */
final class ReviewCommentFormatter {

    /** Hidden marker on everything this agent posts, so later runs can recognise it. */
    static final String MARKER = "<!-- pr-review-agent -->";

    private ReviewCommentFormatter() {
    }

    static String icon(Severity severity) {
        return switch (severity) {
            case CRITICAL -> "🔴";
            case MAJOR -> "🟠";
            case MINOR -> "🟡";
        };
    }

    static String inlineBody(Severity severity, String message, String suggestion) {
        StringBuilder sb = new StringBuilder();
        sb.append("**").append(icon(severity)).append(' ').append(severity.label()).append("** · ")
                .append(message.trim());
        if (suggestion != null && !suggestion.isBlank()) {
            sb.append("\n\n**Suggestion:**\n").append(suggestion.trim());
        }
        sb.append("\n\n").append(MARKER);
        return sb.toString();
    }

    static String reviewBody(String summary, List<ReviewedFinding> findings,
                             List<SkippedFile> skippedFiles, String commitSha, String modelName) {
        StringBuilder sb = new StringBuilder("## 🤖 AI code review\n\n");
        sb.append(summary == null || summary.isBlank() ? "No summary was produced." : summary.trim())
                .append("\n\n");

        long critical = count(findings, Severity.CRITICAL);
        long major = count(findings, Severity.MAJOR);
        long minor = count(findings, Severity.MINOR);
        long inline = findings.stream().filter(f -> f.placement() == Placement.INLINE).count();

        if (findings.isEmpty()) {
            sb.append("**No issues found.**\n\n");
        } else {
            sb.append("**Findings:** ")
                    .append(icon(Severity.CRITICAL)).append(' ').append(critical).append(" critical · ")
                    .append(icon(Severity.MAJOR)).append(' ').append(major).append(" major · ")
                    .append(icon(Severity.MINOR)).append(' ').append(minor).append(" minor");
            if (inline > 0) {
                sb.append(" — ").append(inline).append(" commented on their lines");
            }
            sb.append("\n\n");
        }

        List<ReviewedFinding> general = findings.stream()
                .filter(f -> f.placement() == Placement.SUMMARY).toList();
        if (!general.isEmpty()) {
            sb.append("### Other notes\n\n");
            for (ReviewedFinding f : general) {
                sb.append("- **").append(icon(f.severity())).append(' ').append(f.severity().label()).append("**");
                if (f.file() != null && !f.file().isBlank()) {
                    sb.append(" `").append(f.file());
                    if (f.line() != null) {
                        sb.append(':').append(f.line());
                    }
                    sb.append('`');
                }
                sb.append(" — ").append(f.message().trim().replace("\n", " "));
                if (f.suggestion() != null && !f.suggestion().isBlank()) {
                    sb.append("\n  *Suggestion:* ").append(f.suggestion().trim().replace("\n", "\n  "));
                }
                sb.append('\n');
            }
            sb.append('\n');
        }

        if (!skippedFiles.isEmpty()) {
            sb.append("<details><summary>").append(skippedFiles.size())
                    .append(skippedFiles.size() == 1 ? " file" : " files").append(" not reviewed</summary>\n\n");
            for (SkippedFile s : skippedFiles) {
                sb.append("- `").append(s.filename()).append("` — ").append(s.reason()).append('\n');
            }
            sb.append("\n</details>\n\n");
        }

        sb.append("<sub>Reviewed commit ").append(commitSha, 0, Math.min(7, commitSha.length()))
                .append(" with ").append(modelName)
                .append(". AI reviews can be wrong; use your judgement.</sub>\n")
                .append(MARKER);
        return sb.toString();
    }

    private static long count(List<ReviewedFinding> findings, Severity severity) {
        return findings.stream().filter(f -> f.severity() == severity).count();
    }
}
