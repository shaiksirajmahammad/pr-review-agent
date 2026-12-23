package com.siraj.pr_review_agent.web;

import java.util.List;

import com.siraj.pr_review_agent.github.ChangedFile;
import com.siraj.pr_review_agent.github.GitHubClient;
import com.siraj.pr_review_agent.history.ReviewHistory;
import com.siraj.pr_review_agent.history.ReviewRecord.Trigger;
import com.siraj.pr_review_agent.review.ReviewOutcome;
import com.siraj.pr_review_agent.review.ReviewService;
import com.siraj.pr_review_agent.security.CurrentUser;
import com.siraj.pr_review_agent.webhook.ReviewJobRunner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The endpoints the web UI uses. Access rules are in SecurityConfig. */
@RestController
public class ReviewController {

    private static final Logger log = LoggerFactory.getLogger(ReviewController.class);

    private final GitHubClient gitHubClient;
    private final ReviewService reviewService;
    private final ReviewJobRunner jobRunner;
    private final ReviewHistory history;

    public ReviewController(GitHubClient gitHubClient, ReviewService reviewService,
                            ReviewJobRunner jobRunner, ReviewHistory history) {
        this.gitHubClient = gitHubClient;
        this.reviewService = reviewService;
        this.jobRunner = jobRunner;
        this.history = history;
    }

    /** Lists the files changed in a pull request, with their diffs. Read-only. */
    @GetMapping("/review")
    public List<ChangedFile> changedFiles(@RequestParam("owner") String owner,
                                          @RequestParam("repo") String repo,
                                          @RequestParam("pr") int pr) {
        PullRequestParams.validate(owner, repo, pr);
        return gitHubClient.listPrFiles(owner, repo, pr);
    }

    /**
     * Reviews a pull request and returns the result. With {@code post=false} it is only a
     * preview: nothing is posted on GitHub. Posting needs the admin role. Every run is saved
     * in the history.
     */
    @PostMapping("/review-agent")
    public ReviewOutcome review(@RequestParam("owner") String owner,
                                @RequestParam("repo") String repo,
                                @RequestParam("pr") int pr,
                                @RequestParam(value = "post", defaultValue = "true") boolean post,
                                Authentication auth) {
        PullRequestParams.validate(owner, repo, pr);
        if (post && !CurrentUser.isAdmin(auth)) {
            throw new ForbiddenException("Only admins can post reviews on GitHub. Run a preview instead.");
        }
        String user = CurrentUser.login(auth);
        long started = System.currentTimeMillis();
        try {
            ReviewOutcome outcome = reviewService.review(owner, repo, pr, post);
            save(() -> history.recordOutcome(Trigger.MANUAL, user, owner, repo, pr, outcome));
            return outcome;
        } catch (RuntimeException e) {
            long duration = System.currentTimeMillis() - started;
            save(() -> history.recordFailure(Trigger.MANUAL, user, owner, repo, pr,
                    String.valueOf(e.getMessage()), duration));
            throw e;
        }
    }

    /** Webhook-started reviews running now, the GitHub login mode and today's usage. */
    @GetMapping("/reviews/recent")
    public ReviewJobRunner.JobsView status() {
        return jobRunner.jobs();
    }

    /** Saved reviews, newest first; optionally only one repository. */
    @GetMapping("/reviews/history")
    public List<ReviewHistory.ReviewSummary> historyList(
            @RequestParam(value = "owner", required = false) String owner,
            @RequestParam(value = "repo", required = false) String repo,
            @RequestParam(value = "limit", defaultValue = "50") int limit) {
        return history.recent(owner, repo, limit);
    }

    /** One saved review with all its findings. */
    @GetMapping("/reviews/{id:\\d+}")
    public ReviewHistory.ReviewDetail historyDetail(@PathVariable("id") long id) {
        return history.find(id).orElseThrow(() -> new NotFoundException("No saved review with id " + id));
    }

    /** History is best-effort: a database problem must not lose the review result. */
    private static void save(Runnable write) {
        try {
            write.run();
        } catch (RuntimeException e) {
            log.error("Could not save the review in the history", e);
        }
    }
}
