package com.siraj.pr_review_agent.review;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.siraj.pr_review_agent.github.ChangedFile;
import com.siraj.pr_review_agent.github.DiffParser;
import com.siraj.pr_review_agent.github.ExistingComment;
import com.siraj.pr_review_agent.github.GitHubClient;
import com.siraj.pr_review_agent.github.InlineComment;
import com.siraj.pr_review_agent.github.PullRequest;
import com.siraj.pr_review_agent.review.ReviewOutcome.Placement;
import com.siraj.pr_review_agent.review.ReviewOutcome.ReviewedFinding;
import com.siraj.pr_review_agent.review.ReviewOutcome.Stats;
import com.siraj.pr_review_agent.review.ReviewReport.Finding;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Reviews one pull request from start to finish:
 * <ol>
 *   <li>read the PR and the repository's settings</li>
 *   <li>pick the files worth reviewing and split them into batches that fit the model</li>
 *   <li>ask the model to review each batch (it may call tools for more context)</li>
 *   <li>check every finding against the real diff and drop ones already posted</li>
 *   <li>post one review: a summary plus comments on the exact lines</li>
 * </ol>
 */
@Service
public class ReviewService {

    /** Annotated diff characters per model call; larger PRs are reviewed in several parts. */
    static final int BATCH_CHAR_BUDGET = 60_000;
    /** At most this many model calls per review; files beyond that are listed as skipped. */
    static final int MAX_BATCHES = 8;

    private static final Logger log = LoggerFactory.getLogger(ReviewService.class);

    private final GitHubClient gitHub;
    private final RepoConfigLoader configLoader;
    private final ReviewModel model;
    private final String modelName;

    public ReviewService(GitHubClient gitHub, RepoConfigLoader configLoader, ReviewModel model,
                         @Value("${spring.ai.google.genai.chat.model:Gemini}") String modelName) {
        this.gitHub = gitHub;
        this.configLoader = configLoader;
        this.model = model;
        this.modelName = modelName;
    }

    /**
     * @param post true to post the review on GitHub; false to only return it (preview)
     */
    public ReviewOutcome review(String owner, String repo, int pr, boolean post) {
        long started = System.currentTimeMillis();
        String name = owner + "/" + repo + "#" + pr;

        // 1. The PR and the repository's settings
        PullRequest pullRequest = gitHub.getPullRequest(owner, repo, pr);
        String headSha = pullRequest.headSha();
        RepoConfig config = configLoader.load(owner, repo, pullRequest.baseSha());

        if (!config.enabled()) {
            log.info("Skipping {}: reviews are turned off in {}", name, RepoConfigLoader.PATH);
            return ReviewOutcome.notReviewed(headSha,
                    "Reviews are turned off for this repository in " + RepoConfigLoader.PATH + ".",
                    List.of(), elapsed(started));
        }

        // 2. Files worth reviewing, in batches
        FileFilter.Selection selection = FileFilter.select(gitHub.listPrFiles(owner, repo, pr), config.ignore());
        List<SkippedFile> skipped = new ArrayList<>(selection.skipped());
        List<List<ChangedFile>> batches = batches(selection.reviewable(), BATCH_CHAR_BUDGET);
        if (batches.size() > MAX_BATCHES) {
            for (List<ChangedFile> extra : batches.subList(MAX_BATCHES, batches.size())) {
                extra.forEach(f -> skipped.add(new SkippedFile(f.filename(), "pull request too large to review in full")));
            }
            batches = batches.subList(0, MAX_BATCHES);
        }
        List<ChangedFile> reviewedFiles = batches.stream().flatMap(List::stream).toList();

        if (reviewedFiles.isEmpty()) {
            log.info("Nothing to review in {}: {} files skipped", name, skipped.size());
            return ReviewOutcome.notReviewed(headSha,
                    "Nothing to review: none of the changed files has a diff worth reviewing.",
                    List.copyOf(skipped), elapsed(started));
        }

        // 3. Ask the model, one batch at a time
        ReviewTools tools = new ReviewTools(gitHub, owner, repo, headSha);
        String systemPrompt = ReviewPrompts.system(config.instructions());
        List<String> summaries = new ArrayList<>();
        List<Finding> findings = new ArrayList<>();
        long tokens = 0;

        for (int i = 0; i < batches.size(); i++) {
            String userPrompt = ReviewPrompts.user(owner, repo, pr, i + 1, batches.size(), batches.get(i));
            ReviewModel.Result result = model.review(systemPrompt, userPrompt, tools);
            tokens += result.totalTokens();
            if (result.report().summary() != null && !result.report().summary().isBlank()) {
                summaries.add(result.report().summary().trim());
            }
            findings.addAll(result.report().findingsOrEmpty());
        }

        // 4. Keep findings that matter, check them against the diff, skip repeats
        List<Finding> kept = findings.stream()
                .filter(f -> f.message() != null && !f.message().isBlank())
                .filter(f -> Severity.parse(f.severity()).isAtLeast(config.minSeverity()))
                .toList();
        FindingValidator.Split split = FindingValidator.split(kept, reviewedFiles);
        Set<String> alreadyCommented = post ? linesAlreadyCommented(owner, repo, pr) : Set.of();

        List<ReviewedFinding> outcomeFindings = new ArrayList<>();
        List<InlineComment> inlineComments = new ArrayList<>();
        Set<String> commentedThisRun = new HashSet<>();

        for (Finding f : split.inline()) {
            Severity severity = Severity.parse(f.severity());
            String key = f.file() + ":" + f.line();
            if (alreadyCommented.contains(key) || !commentedThisRun.add(key)) {
                outcomeFindings.add(reviewed(f, severity, Placement.ALREADY_POSTED));
            } else {
                outcomeFindings.add(reviewed(f, severity, Placement.INLINE));
                inlineComments.add(new InlineComment(f.file(), f.line(),
                        ReviewCommentFormatter.inlineBody(severity, f.message(), f.suggestion())));
            }
        }
        for (Finding f : split.general()) {
            outcomeFindings.add(reviewed(f, Severity.parse(f.severity()), Placement.SUMMARY));
        }
        outcomeFindings.sort(Comparator.comparing(ReviewedFinding::severity));

        String summary = combineSummaries(summaries);

        // 5. Post the review
        if (post) {
            String body = ReviewCommentFormatter.reviewBody(summary, outcomeFindings, skipped, headSha, modelName);
            gitHub.postReview(owner, repo, pr, headSha, body, inlineComments);
        }

        Stats stats = new Stats(reviewedFiles.size(), skipped.size(), batches.size(), tokens, elapsed(started));
        log.info("Reviewed {} at {}: {} files, {} skipped, {} model calls, {} tokens, {} findings ({} inline), {} ms, posted={}",
                name, headSha.substring(0, 7), stats.filesReviewed(), stats.filesSkipped(), stats.modelCalls(),
                stats.totalTokens(), outcomeFindings.size(), inlineComments.size(), stats.durationMillis(), post);

        return new ReviewOutcome(headSha, true, post, summary, List.copyOf(outcomeFindings),
                List.copyOf(skipped), stats);
    }

    /** "path:line" of every comment this agent already left on the PR. */
    private Set<String> linesAlreadyCommented(String owner, String repo, int pr) {
        Set<String> keys = new HashSet<>();
        for (ExistingComment c : gitHub.listReviewComments(owner, repo, pr)) {
            if (c.line() != null && c.body() != null && c.body().contains(ReviewCommentFormatter.MARKER)) {
                keys.add(c.path() + ":" + c.line());
            }
        }
        return keys;
    }

    /** Groups files, in order, so each group's annotated diff stays within the budget. */
    static List<List<ChangedFile>> batches(List<ChangedFile> files, int charBudget) {
        List<List<ChangedFile>> batches = new ArrayList<>();
        List<ChangedFile> current = new ArrayList<>();
        int size = 0;
        for (ChangedFile file : files) {
            int fileSize = DiffParser.annotate(file.patch()).length();
            if (!current.isEmpty() && size + fileSize > charBudget) {
                batches.add(current);
                current = new ArrayList<>();
                size = 0;
            }
            current.add(file);
            size += fileSize;
        }
        if (!current.isEmpty()) {
            batches.add(current);
        }
        return batches;
    }

    private static String combineSummaries(List<String> summaries) {
        if (summaries.isEmpty()) {
            return "";
        }
        if (summaries.size() == 1) {
            return summaries.getFirst();
        }
        StringBuilder sb = new StringBuilder("This pull request was reviewed in ")
                .append(summaries.size()).append(" parts.\n\n");
        for (int i = 0; i < summaries.size(); i++) {
            sb.append("**Part ").append(i + 1).append(":** ").append(summaries.get(i)).append("\n\n");
        }
        return sb.toString().trim();
    }

    private static ReviewedFinding reviewed(Finding f, Severity severity, Placement placement) {
        return new ReviewedFinding(f.file(), f.line(), severity, f.message().trim(),
                f.suggestion() == null ? null : f.suggestion().trim(), placement);
    }

    private static long elapsed(long started) {
        return System.currentTimeMillis() - started;
    }
}
