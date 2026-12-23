package com.siraj.pr_review_agent.github;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Chooses how the app authenticates to GitHub: as a GitHub App when an app ID and private
 * key are configured, otherwise with the personal token.
 */
@Configuration
public class GitHubAuthConfig {

    private static final Logger log = LoggerFactory.getLogger(GitHubAuthConfig.class);

    @Bean
    public GitHubAuth gitHubAuth(@Value("${github.app-id:}") String appId,
                                 @Value("${github.private-key:}") String privateKey,
                                 @Value("${github.private-key-path:}") String privateKeyPath,
                                 @Value("${github.token:}") String token) {
        GitHubAuth auth;
        if (!appId.isBlank()) {
            String pem = privateKey;
            if (pem.isBlank() && !privateKeyPath.isBlank()) {
                try {
                    pem = Files.readString(Path.of(privateKeyPath));
                } catch (IOException e) {
                    throw new IllegalStateException("Could not read the GitHub App private key from "
                            + privateKeyPath, e);
                }
            }
            if (pem.isBlank()) {
                throw new IllegalStateException("GITHUB_APP_ID is set, so set GITHUB_APP_PRIVATE_KEY_PATH "
                        + "(or GITHUB_APP_PRIVATE_KEY) to the app's private key as well");
            }
            auth = new GitHubAppAuth(appId.trim(), AppJwt.parsePrivateKey(pem));
        } else {
            auth = GitHubAuth.personalToken(token);
        }
        log.info("GitHub authentication: {}", auth.mode());
        return auth;
    }
}
