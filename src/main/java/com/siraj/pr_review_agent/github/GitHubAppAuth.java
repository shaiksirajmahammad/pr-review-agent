package com.siraj.pr_review_agent.github;

import java.security.PrivateKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * GitHub App authentication. People install the app on their repositories; for each
 * installation GitHub issues a token that lasts one hour. This class:
 * <ol>
 *   <li>signs a JWT with the app's private key to prove it is the app,</li>
 *   <li>finds the installation that covers a repository,</li>
 *   <li>exchanges the JWT for that installation's token, and caches it until shortly
 *       before it expires.</li>
 * </ol>
 * Nobody who installs the app ever creates or shares a token.
 */
public class GitHubAppAuth implements GitHubAuth {

    /** Renew tokens this long before GitHub's expiry, so none expires mid-review. */
    static final Duration RENEW_BEFORE_EXPIRY = Duration.ofMinutes(5);

    private record InstallationJson(Long id) {}
    private record TokenJson(String token, String expires_at) {}
    private record CachedToken(String token, Instant expiresAt) {}

    private final String appId;
    private final PrivateKey privateKey;
    private final RestClient client;
    private final Clock clock;

    private final Map<String, Long> installationByRepo = new ConcurrentHashMap<>();
    private final Map<Long, CachedToken> tokens = new ConcurrentHashMap<>();

    public GitHubAppAuth(String appId, PrivateKey privateKey) {
        this(appId, privateKey, GitHubHttp.builderWithTimeouts(), Clock.systemUTC());
    }

    /** Lets tests bind a mock server and control the clock. */
    GitHubAppAuth(String appId, PrivateKey privateKey, RestClient.Builder builder, Clock clock) {
        this.appId = appId;
        this.privateKey = privateKey;
        this.client = GitHubHttp.configure(builder).build();
        this.clock = clock;
    }

    @Override
    public String mode() {
        return "GitHub App " + appId;
    }

    @Override
    public String tokenFor(String owner, String repo) {
        long installationId = installationByRepo.computeIfAbsent(key(owner, repo),
                k -> findInstallation(owner, repo));
        return tokenForInstallation(installationId);
    }

    @Override
    public void rememberInstallation(String owner, String repo, long installationId) {
        installationByRepo.put(key(owner, repo), installationId);
    }

    @Override
    public void forgetInstallation(long installationId) {
        tokens.remove(installationId);
        installationByRepo.values().removeIf(id -> id == installationId);
    }

    String tokenForInstallation(long installationId) {
        CachedToken cached = tokens.get(installationId);
        if (cached == null || !clock.instant().isBefore(cached.expiresAt().minus(RENEW_BEFORE_EXPIRY))) {
            cached = createToken(installationId);
            tokens.put(installationId, cached);
        }
        return cached.token();
    }

    private long findInstallation(String owner, String repo) {
        InstallationJson json;
        try {
            json = client.get()
                    .uri("/repos/{owner}/{repo}/installation", owner, repo)
                    .header("Authorization", "Bearer " + jwt())
                    .retrieve()
                    .body(InstallationJson.class);
        } catch (HttpClientErrorException.NotFound e) {
            throw new BadRequestException("The GitHub App is not installed on " + owner + "/" + repo
                    + ". Install it on that repository first.");
        }
        if (json == null || json.id() == null) {
            throw new IllegalStateException("GitHub returned no installation for " + owner + "/" + repo);
        }
        return json.id();
    }

    private CachedToken createToken(long installationId) {
        TokenJson json = client.post()
                .uri("/app/installations/{id}/access_tokens", installationId)
                .header("Authorization", "Bearer " + jwt())
                .retrieve()
                .body(TokenJson.class);
        if (json == null || json.token() == null || json.expires_at() == null) {
            throw new IllegalStateException("GitHub returned no token for installation " + installationId);
        }
        return new CachedToken(json.token(), Instant.parse(json.expires_at()));
    }

    private String jwt() {
        return AppJwt.create(appId, privateKey, clock.instant());
    }

    private static String key(String owner, String repo) {
        return (owner + "/" + repo).toLowerCase(Locale.ROOT);
    }
}
