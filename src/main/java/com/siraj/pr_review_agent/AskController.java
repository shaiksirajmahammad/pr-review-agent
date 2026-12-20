package com.siraj.pr_review_agent;

import org.springframework.ai.chat.client.ChatClient;
import com.siraj.pr_review_agent.github.GitHubClient;
import com.siraj.pr_review_agent.github.PullRequestParams;
import com.siraj.pr_review_agent.github.ReviewTools;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AskController {

    private final ChatClient chatClient;
    private final TimeTools timeTools;
    private final GitHubClient gitHubClient;


    public AskController(ChatClient.Builder builder, TimeTools timeTools,GitHubClient gitHubClient) {
        this.chatClient = builder.build();
        this.timeTools = timeTools;
        this.gitHubClient = gitHubClient;


    }

    @GetMapping("/ask")
    public String ask(@RequestParam("question") String question) {
        return chatClient.prompt()
                .system("For questions about the current time in India, call the time tool "
                        + "and return its timestamp exactly as received.")
                .user(question)
                .tools(timeTools)
                .call()
                .content();
    }
    @GetMapping("/ask-file")
    public String askFile(@RequestParam("owner") String owner,
                          @RequestParam("repo") String repo,
                          @RequestParam("pr") int pr,
                          @RequestParam("question") String question) {

        PullRequestParams.validate(owner, repo, pr);

        String commitSha = gitHubClient.getHeadSha(owner, repo, pr);
        ReviewTools reviewTools = ReviewTools.builder()
                .gitHubClient(gitHubClient)
                .owner(owner)
                .repo(repo)
                .commitSha(commitSha)
                .pr(pr)
                .build();

        return chatClient.prompt()
                .system("Use getFileContent to read the requested file before answering.")
                .user(question)
                .tools(reviewTools)
                .call()
                .content();
    }
}