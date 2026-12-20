package com.siraj.pr_review_agent.review;

import java.util.ArrayList;
import java.util.List;

import com.siraj.pr_review_agent.github.ChangedFile;
import com.siraj.pr_review_agent.github.ExistingComment;
import com.siraj.pr_review_agent.github.GitHubClient;
import com.siraj.pr_review_agent.github.InlineComment;
import com.siraj.pr_review_agent.github.PullRequest;
import com.siraj.pr_review_agent.review.ReviewOutcome.Placement;
import com.siraj.pr_review_agent.review.ReviewReport.Finding;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReviewServiceTest {

    private static final String HEAD = "a".repeat(40);
    private static final String BASE = "b".repeat(40);

    // Adds lines 10-12 of UserService.java.
    private static final ChangedFile USER_SERVICE = new ChangedFile("UserService.java", "modified",
            String.join("\n", "@@ -9,3 +9,6 @@", " }", "+String domain(int id) {",
                    "+  return findEmail(id).split(\"@\")[1];", "+}", " }"));

    private GitHubClient gitHub;
    private RepoConfigLoader configLoader;
    private FakeModel model;
    private ReviewService service;

    /** Returns canned reports and records the prompts it was given. */
    static class FakeModel implements ReviewModel {
        final List<ReviewReport> replies = new ArrayList<>();
        final List<String> userPrompts = new ArrayList<>();
        String systemPrompt;

        @Override
        public Result review(String systemPrompt, String userPrompt, Object tools) {
            this.systemPrompt = systemPrompt;
            userPrompts.add(userPrompt);
            return new Result(replies.get(Math.min(userPrompts.size(), replies.size()) - 1), 100);
        }
    }

    @BeforeEach
    void setUp() {
        gitHub = mock(GitHubClient.class);
        configLoader = mock(RepoConfigLoader.class);
        model = new FakeModel();
        service = new ReviewService(gitHub, configLoader, model, "test-model");

        when(gitHub.getPullRequest("octo", "demo", 7)).thenReturn(new PullRequest(HEAD, BASE, false));
        when(configLoader.load("octo", "demo", BASE)).thenReturn(RepoConfig.defaults());
        when(gitHub.listPrFiles("octo", "demo", 7)).thenReturn(List.of(USER_SERVICE));
        when(gitHub.listReviewComments("octo", "demo", 7)).thenReturn(List.of());
    }

    @Test
    void postsValidFindingsInlineAndTheRestInTheSummary() {
        model.replies.add(new ReviewReport("Adds domain().", List.of(
                new Finding("UserService.java", 11, "critical", "NPE if email is unknown", "Check for null"),
                new Finding("UserService.java", 50, "minor", "Made-up line", "n/a"))));

        ReviewOutcome outcome = service.review("octo", "demo", 7, true);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<InlineComment>> comments = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(gitHub).postReview(eq("octo"), eq("demo"), eq(7), eq(HEAD), body.capture(), comments.capture());

        assertEquals(1, comments.getValue().size());
        assertEquals("UserService.java", comments.getValue().getFirst().path());
        assertEquals(11, comments.getValue().getFirst().line());
        assertTrue(comments.getValue().getFirst().body().contains("NPE if email is unknown"));
        assertTrue(body.getValue().contains("Adds domain()."));
        assertTrue(body.getValue().contains("Made-up line"), "invalid finding belongs in the summary");

        assertTrue(outcome.posted());
        assertEquals(Placement.INLINE, outcome.findings().get(0).placement());
        assertEquals(Severity.CRITICAL, outcome.findings().get(0).severity());
        assertEquals(Placement.SUMMARY, outcome.findings().get(1).placement());
        assertTrue(model.userPrompts.getFirst().contains("L11: +"), "model must see line labels");
    }

    @Test
    void previewDoesNotPost() {
        model.replies.add(new ReviewReport("Fine.", List.of()));

        ReviewOutcome outcome = service.review("octo", "demo", 7, false);

        assertFalse(outcome.posted());
        verify(gitHub, never()).postReview(anyString(), anyString(), anyInt(), anyString(), anyString(), any());
        verify(gitHub, never()).listReviewComments(anyString(), anyString(), anyInt());
    }

    @Test
    void doesNotRepeatCommentsFromEarlierRuns() {
        when(gitHub.listReviewComments("octo", "demo", 7)).thenReturn(List.of(
                new ExistingComment("UserService.java", 11, "old\n" + ReviewCommentFormatter.MARKER),
                new ExistingComment("UserService.java", 12, "a human comment")));
        model.replies.add(new ReviewReport("s", List.of(
                new Finding("UserService.java", 11, "major", "same as before", "x"),
                new Finding("UserService.java", 12, "major", "new one", "y"))));

        ReviewOutcome outcome = service.review("octo", "demo", 7, true);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<InlineComment>> comments = ArgumentCaptor.forClass(List.class);
        verify(gitHub).postReview(any(), any(), anyInt(), any(), any(), comments.capture());
        assertEquals(List.of(12), comments.getValue().stream().map(InlineComment::line).toList());
        assertTrue(outcome.findings().stream().anyMatch(f -> f.placement() == Placement.ALREADY_POSTED));
    }

    @Test
    void dropsFindingsBelowTheRepositoryMinimumSeverity() {
        when(configLoader.load("octo", "demo", BASE))
                .thenReturn(new RepoConfig(true, List.of(), Severity.MAJOR, "Prefer Optional."));
        model.replies.add(new ReviewReport("s", List.of(
                new Finding("UserService.java", 10, "minor", "style", "x"),
                new Finding("UserService.java", 11, "major", "bug", "y"))));

        ReviewOutcome outcome = service.review("octo", "demo", 7, false);

        assertEquals(List.of("bug"), outcome.findings().stream().map(ReviewOutcome.ReviewedFinding::message).toList());
        assertTrue(model.systemPrompt.contains("Prefer Optional."), "repo instructions reach the model");
    }

    @Test
    void disabledRepositoryIsNotReviewed() {
        when(configLoader.load("octo", "demo", BASE))
                .thenReturn(new RepoConfig(false, List.of(), Severity.MINOR, ""));

        ReviewOutcome outcome = service.review("octo", "demo", 7, true);

        assertFalse(outcome.reviewed());
        assertTrue(model.userPrompts.isEmpty());
        verify(gitHub, never()).postReview(any(), any(), anyInt(), any(), any(), any());
    }

    @Test
    void nothingToReviewWhenOnlyIgnoredFilesChanged() {
        when(gitHub.listPrFiles("octo", "demo", 7))
                .thenReturn(List.of(new ChangedFile("package-lock.json", "modified", "+x")));

        ReviewOutcome outcome = service.review("octo", "demo", 7, true);

        assertFalse(outcome.reviewed());
        assertEquals(1, outcome.skippedFiles().size());
        assertTrue(model.userPrompts.isEmpty());
    }

    @Test
    void largePullRequestIsReviewedInSeveralParts() {
        String patch = "@@ -1 +1,2 @@\n a\n+" + "x".repeat(15_000);
        List<ChangedFile> files = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            files.add(new ChangedFile("F" + i + ".java", "modified", patch));
        }
        when(gitHub.listPrFiles("octo", "demo", 7)).thenReturn(files);
        model.replies.add(new ReviewReport("part one", List.of()));
        model.replies.add(new ReviewReport("part two", List.of()));

        ReviewOutcome outcome = service.review("octo", "demo", 7, false);

        assertEquals(2, model.userPrompts.size());
        assertEquals(2, outcome.stats().modelCalls());
        assertEquals(6, outcome.stats().filesReviewed());
        assertEquals(200, outcome.stats().totalTokens());
        assertTrue(outcome.summary().contains("part one") && outcome.summary().contains("part two"));
    }
}
