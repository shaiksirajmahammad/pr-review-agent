package com.siraj.pr_review_agent.github;

/**
 * One file changed by a pull request, as returned by GitHub.
 *
 * @param filename path relative to the repository root
 * @param status   added, modified, removed, renamed, ...
 * @param patch    unified diff of the change; null for binary or very large files
 */
public record ChangedFile(String filename, String status, String patch) {

    public boolean isRemoved() {
        return "removed".equals(status);
    }
}
