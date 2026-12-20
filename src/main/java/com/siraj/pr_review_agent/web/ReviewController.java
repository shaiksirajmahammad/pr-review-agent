package com.siraj.pr_review_agent.web;

import java.util.List;

import com.siraj.pr_review_agent.github.ChangedFile;
import com.siraj.pr_review_agent.github.GitHubClient;
import com.siraj.pr_review_agent.review.ReviewOutcome;
import com.siraj.pr_review_agent.review.ReviewService;
import com.siraj.pr_review_agent.webhook.ReviewJobRunner;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The endpoints the web UI uses. */
@RestController
public class ReviewController {

    private final GitHubClient gitHubClient;
    private final ReviewService reviewService;
    private final ReviewJobRunner jobRunner;

    public ReviewController(GitHubClient gitHubClient, ReviewService reviewService, ReviewJobRunner jobRunner) {
        this.gitHubClient = gitHubClient;
        this.reviewService = reviewService;
        this.jobRunner = jobRunner;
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
     * Reviews a pull request and returns the result.
     * With {@code post=false} it is only a preview: nothing is posted on GitHub.
     */
    @PostMapping("/review-agent")
    public ReviewOutcome review(@RequestParam("owner") String owner,
                                @RequestParam("repo") String repo,
                                @RequestParam("pr") int pr,
                                @RequestParam(value = "post", defaultValue = "true") boolean post) {
        PullRequestParams.validate(owner, repo, pr);
        return reviewService.review(owner, repo, pr, post);
    }

    /** Reviews started by the GitHub webhook: running now and recently finished. */
    @GetMapping("/reviews/recent")
    public ReviewJobRunner.JobsView recentJobs() {
        return jobRunner.jobs();
    }
}
