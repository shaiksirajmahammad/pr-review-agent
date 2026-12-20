package com.siraj.pr_review_agent.review;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.siraj.pr_review_agent.github.GitHubClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

/**
 * Reads {@code .pr-review.yml} from the pull request's <b>base</b> commit. Reading it from
 * the base (not the PR's own branch) means a pull request can't change or switch off the
 * rules it is reviewed under.
 */
@Component
public class RepoConfigLoader {

    public static final String PATH = ".pr-review.yml";
    static final int MAX_INSTRUCTIONS_CHARS = 2_000;

    private static final Logger log = LoggerFactory.getLogger(RepoConfigLoader.class);

    private final GitHubClient gitHub;

    public RepoConfigLoader(GitHubClient gitHub) {
        this.gitHub = gitHub;
    }

    public RepoConfig load(String owner, String repo, String baseSha) {
        String yaml;
        try {
            yaml = gitHub.getFileContent(owner, repo, PATH, baseSha);
        } catch (HttpClientErrorException.NotFound e) {
            return RepoConfig.defaults();
        }
        return parse(yaml);
    }

    static RepoConfig parse(String yaml) {
        Object root;
        try {
            root = new Yaml(new SafeConstructor(new LoaderOptions())).load(yaml);
        } catch (YAMLException e) {
            log.warn("Ignoring {}: it is not valid YAML ({})", PATH, e.getMessage());
            return RepoConfig.defaults();
        }
        if (root == null) {
            return RepoConfig.defaults();
        }
        if (!(root instanceof Map<?, ?> map)) {
            log.warn("Ignoring {}: expected key: value settings at the top level", PATH);
            return RepoConfig.defaults();
        }

        boolean enabled = !(map.get("enabled") instanceof Boolean b) || b;

        List<String> ignore = new ArrayList<>();
        if (map.get("ignore") instanceof List<?> list) {
            for (Object item : list) {
                if (item != null && !item.toString().isBlank()) {
                    ignore.add(item.toString().trim());
                }
            }
        }

        Severity minSeverity = map.get("minSeverity") == null
                ? Severity.MINOR
                : Severity.parse(map.get("minSeverity").toString());

        String instructions = map.get("instructions") == null ? "" : map.get("instructions").toString().trim();
        if (instructions.length() > MAX_INSTRUCTIONS_CHARS) {
            instructions = instructions.substring(0, MAX_INSTRUCTIONS_CHARS);
        }

        return new RepoConfig(enabled, List.copyOf(ignore), minSeverity, instructions);
    }
}
