package com.siraj.pr_review_agent.github;

import java.util.ArrayList;
import java.util.List;

import lombok.Builder;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

/**
 * Per-request tools bound to one pull request. Not a Spring bean: a new
 * instance is built for each review so the model can only see that PR.
 */
public class ReviewTools {

    /** Patches longer than this are left out so one huge file can't fill the model's context. */
    static final int MAX_PATCH_CHARS_PER_FILE = 20_000;
    /** Once this many patch characters have been returned, the remaining patches are left out. */
    static final int MAX_TOTAL_PATCH_CHARS = 150_000;

    private final GitHubClient gitHubClient;
    private final String owner;
    private final String repo;
    private final String commitSha;
    private final int pr;

    @Builder
    public ReviewTools(GitHubClient gitHubClient, String owner,
                       String repo, String commitSha, int pr) {
        this.gitHubClient = gitHubClient;
        this.owner = owner;
        this.repo = repo;
        this.commitSha = commitSha;
        this.pr = pr;
    }

    @Tool(description = "Read a file at the commit being reviewed. "
            + "Supply its repository path, for example src/main/java/UserService.java.")
    public String getFileContent(
            @ToolParam(description = "Path of the file relative to the repository root") String path) {
        return gitHubClient.getFileContent(owner, repo, path, commitSha);
    }

    @Tool(description = "List the files changed in this pull request and return their patches. "
            + "Very large patches are replaced by a note; read such files with getFileContent.")
    public List<ChangedFile> getChangedFiles() {
        return limitPatchSizes(gitHubClient.listPrFiles(owner, repo, pr));
    }

    @Tool(description = "Search the repository's default branch for a Java method name "
            + "and return matching file paths. Search results may be incomplete.")
    public List<String> searchCode(
            @ToolParam(description = "The method name to search for") String methodName) {
        return gitHubClient.searchCode(owner, repo, methodName);
    }

    static List<ChangedFile> limitPatchSizes(List<ChangedFile> files) {
        List<ChangedFile> limited = new ArrayList<>(files.size());
        int total = 0;
        for (ChangedFile file : files) {
            String patch = file.patch();
            if (patch == null) {
                limited.add(file);
            } else if (patch.length() > MAX_PATCH_CHARS_PER_FILE) {
                limited.add(new ChangedFile(file.filename(),
                        "[patch omitted: " + patch.length() + " characters, too large to include]"));
            } else if (total + patch.length() > MAX_TOTAL_PATCH_CHARS) {
                limited.add(new ChangedFile(file.filename(),
                        "[patch omitted: total patch size limit for this review reached]"));
            } else {
                total += patch.length();
                limited.add(file);
            }
        }
        return limited;
    }
}
