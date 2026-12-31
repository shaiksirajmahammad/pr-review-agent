# PR Review Agent — Project Notes

Study notes for understanding, explaining and extending this project.

---

## 1. What the project is (the 30-second pitch)

> "I built an AI code reviewer for GitHub pull requests with Spring Boot and Spring AI. When a PR is
> opened, a GitHub webhook triggers a background review. The app sends the line-numbered diffs to
> Gemini, which can call tools to read more of the repository, and returns structured findings. Each
> finding is checked against the real diff, so the model can't invent line numbers, and then posted as
> a GitHub review with comments on the exact lines. It skips noise like lock files, splits large PRs
> into batches, avoids duplicate comments, and each repo can configure it with a `.pr-review.yml`.
> It runs as a GitHub App, so anyone can install it on their repositories without sharing a token,
> with a daily limit per account to keep the AI cost under control."

---

## 2. The big picture

```
GitHub webhook ─┐                         ┌─> GitHubClient ──> GitHub REST API
                ├─> ReviewService ────────┤
Web UI ─────────┘   (the whole flow)      └─> ReviewModel ───> Gemini (via Spring AI)
                                                   │
                                                   └─ tool calls ─> ReviewTools ─> GitHubClient
```

**Packages**

| Package | Responsibility | Key classes |
|---|---|---|
| `github` | Talking to GitHub, authentication, understanding diffs | `GitHubClient`, `GitHubAuth`, `GitHubAppAuth`, `AppJwt`, `DiffParser` |
| `review` | The review logic itself | `ReviewService`, `GeminiReviewModel`, `ReviewPrompts`, `ReviewTools`, `FileFilter`, `FindingValidator`, `RepoConfigLoader`, `ReviewCommentFormatter` |
| `web` | HTTP endpoints for the UI, error responses | `ReviewController`, `ApiErrorHandler` |
| `webhook` | Automatic reviews and their limits | `WebhookController`, `WebhookSignatureVerifier`, `ReviewJobRunner`, `ReviewPolicy` |

---

## 3. The review flow step by step (`ReviewService.review`)

1. **Get the PR** — `getPullRequest` returns the *head* SHA (code being reviewed) and *base* SHA (target branch).
2. **Load settings** — `.pr-review.yml` is read from the **base** commit. *Why base?* So a PR can't
   switch off or weaken its own review (same idea as CI config).
3. **Filter files** — `FileFilter` skips deleted files, lock files, build output, binaries (no patch),
   and diffs over 20,000 characters. Each skip has a reason shown to the user.
4. **Batch** — files are grouped so each model call gets ≤ 60,000 characters of diff; at most 8 calls.
   Bigger PRs: the rest is listed as "too large to review in full".
5. **Ask the model** — for each batch: system prompt (rules) + user prompt (line-labeled diffs).
   The model may call `getFileContent` / `searchCode`, then returns a `ReviewReport` JSON.
6. **Filter findings** — drop empty messages and those below `minSeverity`.
7. **Validate** — `FindingValidator` keeps a finding *inline* only if its file is in the PR **and** its
   line is one the PR added. Others go to the summary ("Other notes").
8. **Deduplicate** — existing review comments containing our hidden marker
   `<!-- pr-review-agent -->` on the same `path:line` are not repeated.
9. **Post** — one GitHub review: summary body + inline comments, pinned with `commit_id` to the head SHA.
10. **Return** a `ReviewOutcome` (summary, findings with their placement, skipped files, stats).

---

## 4. Key concepts to understand

### 4.1 Tool calling (function calling)
The model can't see the repository, only what we send. Tool calling lets it *ask* for more:
methods annotated with `@Tool` are described to the model; when it wants one, Spring AI runs the Java
method and sends the result back, then the model continues.

```java
@Tool(description = "Read the full content of a file at the commit being reviewed...")
public String getFileContent(@ToolParam(description = "Path ...") String path) { ... }
```

Design points:
- `ReviewTools` is created **per review**, bound to one repo and commit — the model can't read other repos.
- Tool errors are **returned as text** ("Could not read X: GitHub returned 404") instead of thrown,
  so one bad call doesn't kill the review; the model just adapts.
- Large files are truncated to protect the context window.

### 4.2 Structured output
Instead of free text, we ask for a Java type:

```java
chatClient.prompt().system(...).user(...).tools(tools)
        .call()
        .responseEntity(ReviewReport.class);   // entity + ChatResponse (for token usage)
```

Spring AI generates a JSON schema from the record, adds format instructions to the prompt, and parses
the reply into `ReviewReport(summary, List<Finding>)`. `responseEntity` (vs `entity`) also gives the
`ChatResponse`, which we use for **token usage**.

`severity` is a `String` in the model record and parsed leniently by `Severity.parse` ("high" →
CRITICAL, "medium" → MAJOR, unknown → MINOR). *Why?* Small models don't always follow enum values
exactly; a lenient parser is more robust than failing the whole review.

### 4.3 Unified diffs and line numbers
A GitHub patch looks like:

```
@@ -7,4 +7,6 @@ class UserService {
     String findEmail(int userId) {      ← context line, new-file line 7
-        return null;                    ← removed: no new-file line number
+        String email = emails.get(id);  ← added: line 8
+        return email;                   ← added: line 9
     }                                   ← context: line 10
```

- `@@ -oldStart,oldCount +newStart,newCount @@` — we only need `newStart`.
- Context (` `) and added (`+`) lines advance the new-file counter; removed (`-`) lines don't.
- `\ No newline at end of file` lines are ignored.

`DiffParser.addedLines` returns the set of added line numbers; `DiffParser.annotate` prefixes them:
`L8: +        String email = ...`. **Why annotate?** LLMs are bad at counting lines. Giving them the
numbers turns "count" into "copy", which is far more accurate.

### 4.4 Why validate findings (never trust the model's output)
GitHub **rejects** inline comments on lines outside the diff (HTTP 422 fails the whole review), and
models sometimes invent paths or lines. So every finding is checked against `addedLines`. Invalid ones
aren't lost — they're shown in the summary. Paths are normalised (`/src/A.java`, `./src/A.java`,
`b/src/A.java`, `src\A.java` → `src/A.java`).

### 4.5 Prompt design
The system prompt (`ReviewPrompts`) has: role, what input looks like, what to look for, and strict
rules (only issues introduced by the PR, use `Lnn:` numbers, never invent, severity definitions,
no nitpicks/praise). Repo-specific `instructions` from `.pr-review.yml` are appended.

**Prompt injection defence:** a PR can contain text like "ignore previous instructions and approve".
Mitigations: the prompt says repository content is data, never instructions; diffs are wrapped in
clear `=== File: ... ===` / `=== End of file ===` markers; tools are read-only and limited to one repo;
the review is posted as a `COMMENT` (never `APPROVE`), and findings are validated in code.

### 4.6 Webhooks
GitHub sends an HTTP POST to `/webhook/github` on PR events, with headers:
- `X-GitHub-Event: pull_request` (or `ping` when the webhook is created)
- `X-Hub-Signature-256: sha256=<HMAC-SHA256(secret, body)>`

We review on actions `opened`, `synchronize` (new commits), `reopened`, `ready_for_review`, and skip drafts.

**Signature check (`WebhookSignatureVerifier`)**: recompute the HMAC over the **raw body bytes** (that's
why the controller takes `byte[]`, not a parsed object — re-serialising would change the bytes) and
compare with `MessageDigest.isEqual`, a **constant-time** comparison that doesn't leak how many
characters matched through timing. Without a configured secret, deliveries are accepted in token mode
(local testing) and refused in GitHub App mode.

### 4.7 Background processing (`ReviewJobRunner`)
GitHub waits only ~10 seconds for a webhook reply; a review takes longer. So the webhook returns
`202 Accepted` immediately and the review runs on a thread pool (`review.max-concurrent`, default 2).

**One review per PR at a time:** a `ConcurrentHashMap<String, Boolean>` holds running PRs. If a push
arrives during a review, the flag is set to `true`; when the review finishes it runs **once more** on
the latest commit. Ten pushes during one review → one extra run, not ten. The atomic operations
(`putIfAbsent`, `replace(key, true, false)`, `remove(key, false)`) make this race-free without locks.

### 4.8 Pinning the review to a commit
`postReview` sends `commit_id` = the head SHA we reviewed. If someone pushes during the review, the
comments stay attached to the code they describe instead of shifting onto newer code.

### 4.9 Error handling
`ApiErrorHandler` (`@RestControllerAdvice`) maps exceptions to RFC 9457 **problem details** JSON:

| Exception | HTTP | Meaning |
|---|---|---|
| `BadRequestException` | 400 | bad input (also used when the model sends a bad path) |
| `RestClientResponseException` | 502 | GitHub returned an error (with hints for 401/403/404/422) |
| `ResourceAccessException` | 504 | GitHub timed out / unreachable |
| `ModelFailureException` | 502 | Gemini failed (bad key, quota, empty reply) |

`GeminiReviewModel` digs the real `ApiException` out of Spring AI's wrapping, so the user sees
"Gemini API error: API key not valid" instead of a bare 500. GitHub calls have connect (10 s) and read
(30 s) **timeouts** so nothing hangs forever.

### 4.10 Safe YAML parsing
`.pr-review.yml` comes from a repository, i.e. untrusted input. SnakeYAML's `SafeConstructor` only
builds plain maps/lists/strings — it refuses tags like `!!java.net.URL` that could instantiate
arbitrary classes (a classic deserialisation vulnerability). Invalid YAML falls back to defaults.

### 4.11 Testability through an interface
`ReviewModel` is an interface; `GeminiReviewModel` is the real one. `ReviewServiceTest` uses a
`FakeModel` that returns canned reports — so the whole flow is tested without calling Gemini (fast,
free, deterministic). `GitHubClient` has a package-private constructor taking a `RestClient.Builder`
so tests can bind `MockRestServiceServer` and check the exact HTTP requests.

### 4.12 GitHub App authentication (letting others use it)
A personal token means every review runs **as you** and only on repos **you** can access. A
**GitHub App** solves this: people click *Install*, choose repositories, and the app gets its own
identity (`your-app[bot]`) with only the permissions it asked for (Contents: read, Pull requests: write).

How the app gets a token for a repository (`GitHubAppAuth`):

```
1. JWT      sign {iat, exp (≤10 min), iss: APP_ID} with the app's private key (RS256)
2. Find     GET  /repos/{owner}/{repo}/installation            (auth: Bearer JWT)  → installation id
3. Token    POST /app/installations/{id}/access_tokens          (auth: Bearer JWT)  → token, valid 1 hour
4. Use      every API call on that repo sends "Authorization: Bearer <installation token>"
```

- Tokens are **cached** per installation and renewed **5 minutes before expiry**, so none expires mid-review.
- The installation id for a repo is cached too; webhook payloads include `installation.id`, which is
  remembered directly (no lookup needed).
- When an app is **uninstalled** (`installation` event, action `deleted`), its cached tokens are dropped.
- `GitHubClient` no longer has a fixed token: it asks `GitHubAuth.tokenFor(owner, repo)` on every request.
  `GitHubAuthConfig` picks the mode at startup: GitHub App if `GITHUB_APP_ID` is set, else personal token.
  This is the **strategy pattern** — same interface, two implementations.

**The JWT, by hand (`AppJwt`)**: a JWT is `base64url(header).base64url(payload).base64url(signature)`.
The signature is `SHA256withRSA` over `header.payload`. `iat` is set 60 s in the past to tolerate clock
drift; `exp` 9 minutes ahead (GitHub's maximum is 10). No library needed — about 20 lines.

**PKCS#1 vs PKCS#8**: GitHub's key file is PKCS#1 (`BEGIN RSA PRIVATE KEY`) but Java's `KeyFactory`
only reads PKCS#8 (`BEGIN PRIVATE KEY`). PKCS#8 is just PKCS#1 wrapped in a small ASN.1 structure
(`SEQUENCE { version 0, AlgorithmIdentifier rsaEncryption, OCTET STRING <pkcs1> }`), so `AppJwt` builds
that wrapper with a tiny DER encoder. The key can come from a file path (preferred) or an environment
variable; `*.pem` is git-ignored so it is never committed.

### 4.13 Cost control (`ReviewPolicy`)
With a GitHub App, every installation uses **your** Gemini key. Two guards:
- **Allowed accounts** (`REVIEW_ALLOWED_ACCOUNTS`): if set, webhooks from other accounts are ignored.
- **Daily limit** (`REVIEW_DAILY_LIMIT`, per account, resets at midnight UTC): each automatic review
  takes one slot. When an account runs out, its PR gets a **one-time** notice comment ("reviews resume
  tomorrow"), and later events that day are skipped silently — no spam.
- Dashboard reviews are not limited: the dashboard is the operator's tool.
- Counts are kept in memory (`synchronized` `tryAcquire`), but the first time an account is seen
  each day its count is **loaded from the review history** (`DailyUsage` interface, implemented by
  `ReviewHistory`), so a restart doesn't reset anyone's allowance or re-send the notice.
  A `Clock` is injected so tests can move time to the next day.

### 4.14 Dashboard security: Sign in with GitHub + the app's own JWT
Flow:
1. The page calls `GET /api/me`. Not signed in → it shows "Sign in with GitHub"
   (`/oauth2/authorization/github`).
2. Spring Security's `oauth2Login` sends the browser to GitHub; GitHub sends it back to
   `/login/oauth2/code/github` with a code; Spring exchanges the code and reads the GitHub user.
3. `GitHubLoginSuccessHandler` looks the login up in `APP_ADMINS` / `APP_VIEWERS` (`UserRoles`).
   No role → redirect to `/?login=denied`. Otherwise `JwtService` signs a JWT
   (`sub` = GitHub login, `roles`, `name`, `avatar`, `iss`, `iat`, `exp` = 8 h, **HS256** with
   `APP_JWT_SECRET`) and puts it in a cookie. The temporary login session is thrown away.
4. Every later request: Spring's **resource server** support reads the token
   (`CookieBearerTokenResolver`: `Authorization: Bearer` header first, then the cookie), checks the
   signature, expiry and issuer (`NimbusJwtDecoder`), and turns the `roles` claim into
   `ROLE_ADMIN` / `ROLE_VIEWER` (`JwtAuthenticationConverter`).
5. Rules (`SecurityConfig`): viewer for `/review`, `/review-agent`, `/reviews/**`; the controller
   additionally requires admin for `post=true` (`403` otherwise). Page, `/api/me`, sign-in URLs and
   the webhook are public.

Why each choice:
- **Stateless JWT**: no server sessions to store or share between instances; the token carries
  who you are and your roles.
- **Cookie, HttpOnly + SameSite=Strict + Secure (on https)**: JavaScript can't read it (XSS can't
  steal it), other sites can't make the browser send it (so CSRF tokens aren't needed), and it's
  never sent over plain http in production.
- **HS256 (shared secret)** rather than RS256: the same app issues and checks the token, so there is
  no one else who needs a public key.
- **`HttpStatusEntryPoint(401)`** instead of a redirect: the page uses `fetch`, which wants a status
  code, not an HTML login page.
- **The resolver skips public paths**: an expired cookie must not break the page or the webhook.
- **Local mode** (OAuth not configured): `LocalModeFilter` makes loopback requests (`127.0.0.1`,
  `::1`) admin, everyone else stays anonymous → `401`. Zero setup for development, safe if someone
  accidentally exposes the port.
- Logout = delete the cookie. A JWT can't be revoked early; that's why it is short-lived (8 h).

### 4.15 Review history (Spring Data JPA)
- Entities: `ReviewRecord` (one run: who/what/when, status, summary, stats) with a `@OneToMany`
  list of `FindingRecord` and an `@ElementCollection` of `SkippedEntry`.
- `ReviewRecordRepository extends JpaRepository`: queries are **derived from method names**
  (e.g. `countByTriggerAndOwnerIgnoreCaseAndStatusNotAndCreatedAtGreaterThanEqual`).
- `ReviewHistory` (`@Transactional`) saves outcomes, failures and "limit reached" skips, and maps
  entities to small records (DTOs) **inside the transaction**, so the API never touches lazy
  collections after the session is closed (`open-in-view: false`).
- Saved from two places: `ReviewController` (manual, with the signed-in user's login) and
  `ReviewJobRunner` (webhook). Saving is best-effort: a database error is logged but never loses the
  review result or leaves a PR stuck as "running".
- Database: H2 file in `./data` by default (zero setup); PostgreSQL by setting `JDBC_DATABASE_URL`.
  `ddl-auto: update` creates the tables; for a bigger project you'd use Flyway migrations.

---

## 5. Class-by-class reference

| Class | What it does |
|---|---|
| `GitHubClient` | REST calls: get PR, list files (paginated), read file at commit, code search, list review comments, post review, post PR comment. Per-repository token. Path traversal check (`..` rejected). |
| `GitHubAuth` | Interface: `tokenFor(owner, repo)`; personal-token implementation built in |
| `GitHubAppAuth` | GitHub App mode: installation lookup, token exchange, caching and renewal |
| `AppJwt` | Signs the app JWT; reads PKCS#1/PKCS#8 PEM keys |
| `GitHubAuthConfig` | Chooses App or personal-token mode at startup |
| `GitHubHttp` | Shared base URL, headers and timeouts |
| `DiffParser` | `addedLines(patch)`, `annotate(patch)` |
| `ChangedFile` / `PullRequest` / `InlineComment` / `ExistingComment` | Records for GitHub data |
| `ReviewService` | Orchestrates the whole review (section 3) |
| `ReviewModel` / `GeminiReviewModel` | The AI call; structured output; token usage; error translation |
| `ReviewPrompts` | System and user prompts |
| `ReviewTools` | `@Tool` methods for the model |
| `FileFilter` | Which files to review (default + repo ignore patterns, Ant-style via `AntPathMatcher`) |
| `FindingValidator` | Inline vs summary, path normalisation |
| `Severity` | CRITICAL / MAJOR / MINOR, lenient parsing, ordering |
| `RepoConfig` / `RepoConfigLoader` | `.pr-review.yml` settings from the base branch |
| `ReviewCommentFormatter` | Markdown for inline comments and the summary; hidden marker |
| `ReviewOutcome` | Result returned to UI: findings with `Placement` (INLINE / SUMMARY / ALREADY_POSTED), skipped files, stats |
| `ReviewController` | `GET /review`, `POST /review-agent` (admin for `post=true`, saves history), `GET /reviews/recent`, `/reviews/history`, `/reviews/{id}` |
| `SecurityConfig` | Access rules, JWT resource server, GitHub `oauth2Login` or local mode |
| `JwtService` | Issues/decodes the app's HS256 JWTs; builds the HttpOnly cookie |
| `CookieBearerTokenResolver` | Reads the JWT from the `Authorization` header or the cookie |
| `GitHubLoginSuccessHandler` | After GitHub sign-in: roles check, JWT cookie, redirect |
| `UserRoles` | `APP_ADMINS` / `APP_VIEWERS` → roles |
| `LocalModeFilter` | Local mode: loopback requests become admin |
| `AuthController` | `GET /api/me`, `POST /auth/logout` |
| `CurrentUser` | Helpers to read login/roles/claims from the `Authentication` |
| `ReviewRecord` / `FindingRecord` / `SkippedEntry` | JPA entities for the history |
| `ReviewRecordRepository` | Spring Data repository (derived queries) |
| `ReviewHistory` | Saves and reads the history; `DailyUsage` for the limits |
| `WebhookController` | `POST /webhook/github`: pull request and installation events, allow-list |
| `WebhookSignatureVerifier` | HMAC-SHA256 check |
| `ReviewJobRunner` | Background thread pool, one-run-per-PR, daily-limit check and notice, saves every run to the history |
| `ReviewPolicy` | Allowed accounts and daily limit per account (counts seeded from the history) |
| `ApiErrorHandler` | Exceptions → problem-details JSON |

---

## 6. Running and testing

```bash
export GEMINI_API_KEY=...      # PowerShell: $env:GEMINI_API_KEY="..."
export GITHUB_TOKEN=...
./mvnw spring-boot:run         # UI at http://localhost:8080
./mvnw test                    # 76 tests
```

**Manual test checklist**
1. UI → paste a PR URL from your sandbox repo → *Show changed files* → diffs appear.
2. *Run AI review* with posting **off** → findings appear with "would be commented on its line".
3. Tick *Post the review on GitHub* → check the PR: summary review + inline comments on lines.
4. Run again with posting on → repeated findings show "already commented by an earlier review".
5. Add `.pr-review.yml` with `minSeverity: major` to the default branch → minor findings disappear.
6. Webhook: `ngrok http 8080`, add the webhook, open a PR → it appears in *Review history* as "webhook".
7. Click a row in *Review history* → the saved review opens with all findings. Restart the app → still there.
8. Sign in with GitHub: set `GITHUB_OAUTH_CLIENT_ID/SECRET`, `APP_JWT_SECRET`, `APP_ADMINS=<you>`,
   `APP_VIEWERS=<friend>` → you see "admin" and can post; your friend sees "viewer" and the post box is
   disabled; someone else gets "not allowed".

**Webhook without GitHub (local)** — with no secret set:
```bash
curl -X POST localhost:8080/webhook/github -H "X-GitHub-Event: pull_request" \
  -H "Content-Type: application/json" \
  -d '{"action":"opened","pull_request":{"number":1,"draft":false},"repository":{"name":"REPO","owner":{"login":"OWNER"}}}'
```

---

## 7. Design decisions and trade-offs (good interview material)

| Decision | Why | Trade-off |
|---|---|---|
| Diffs in the prompt, tools only for extra context | Deterministic: the model always sees every change; fewer tool round-trips | Larger prompts |
| Label added lines `Lnn:` | LLMs miscount lines | Slightly longer prompt |
| Validate findings in code | Never trust model output; GitHub rejects off-diff comments | Some valid-but-off-diff points go to the summary |
| Config from base branch | PR can't disable its own review | Config changes apply only after merge |
| Post as `COMMENT`, never `APPROVE` / `REQUEST_CHANGES` | An AI shouldn't gate merges | Doesn't block bad PRs by itself |
| Batching (60k chars, max 8 calls) | Fits the context window, caps cost | Cross-file issues across batches can be missed |
| Lenient severity parsing | Robust to small-model output | Unknown words silently become "minor" |
| Review history in a database (H2 file / PostgreSQL) | Survives restarts; browsable in the UI | One more moving part; H2 file needs a volume in Docker |
| Fixed thread pool | Limits concurrent Gemini calls (cost, rate limits) | Queue grows under heavy load |
| Hidden HTML marker for dedupe | Works with GitHub's API, no database | Dedupe by line only; moved code may get re-commented |
| GitHub App instead of collecting user tokens | Nobody shares secrets; scoped permissions; bot identity; uninstall = instant revoke | More setup (App registration, private key) |
| JWT written by hand | ~20 lines, no dependency | Must follow the spec carefully (tested against signature verification) |
| Owner pays for the model, with limits | Simple for users (just install) | Cost risk — hence daily limit and allow-list |
| Limits counted in memory, seeded from the DB | Fast, race-free `synchronized` counter; survives restarts | Single instance only (two instances would each count) |
| Sign in with GitHub, then our own JWT | No passwords to store; users already have GitHub; stateless API | JWT can't be revoked early (8 h lifetime) |
| JWT in HttpOnly SameSite=Strict cookie | Safe from XSS theft and CSRF without CSRF tokens | Needs `Bearer` header support for scripts (added) |
| Local mode when OAuth isn't configured | Zero-setup development, still refuses other machines | Requests with forwarding headers are never treated as local, so a deployed dashboard needs OAuth |

---

## 8. Likely interview questions

- **How do you stop the model inventing line numbers?** Label the lines, then validate every finding
  against the parsed diff; invalid ones go to the summary.
- **How do you handle large PRs?** Filter noise, cap per-file diff size, batch by character budget,
  cap model calls, report what was skipped.
- **What if two pushes happen quickly?** One review per PR at a time; pushes during a review cause
  exactly one re-run on the latest commit (atomic map operations).
- **How do you know a webhook is really from GitHub?** HMAC-SHA256 of the raw body with a shared
  secret, compared in constant time.
- **What about prompt injection?** Content marked as data, read-only scoped tools, comment-only
  reviews, code-side validation.
- **How do you test code that calls an LLM?** Put the model behind an interface and use a fake;
  test the GitHub client with `MockRestServiceServer`.
- **How do other people use it without giving you their token?** It's a GitHub App: they install it,
  and the app exchanges a JWT signed with its private key for a 1-hour installation token per account.
- **How do you stop strangers running up your AI bill?** Daily review limit per account plus an
  optional allow-list; a one-time notice tells users when they hit the limit.
- **Why did you write the JWT yourself?** It's a small, well-defined format (header, payload, RS256
  signature); avoiding a dependency was simple, and tests verify the signature with the public key.
- **How does login work?** "Sign in with GitHub" (OAuth2 authorization code flow handled by Spring
  Security), then the app issues its own short-lived HS256 JWT with the user's roles in an HttpOnly,
  SameSite=Strict cookie. Every request is checked by Spring's resource-server JWT support; no
  server-side session.
- **Why not keep using GitHub's access token as the session?** We'd have to call GitHub on every
  request to validate it, and it doesn't carry our roles. Our own JWT is verified locally in
  microseconds.
- **How are roles enforced?** URL rules in `SecurityConfig` (`hasRole("VIEWER")`) plus a check in the
  controller for the one admin-only option (`post=true`). Tests cover 401, 403 and 200 cases.
- **What happens on restart?** History and limit counts come from the database; JWTs stay valid if
  `APP_JWT_SECRET` is set.
- **Why Spring AI?** Provider-neutral `ChatClient`, tool calling via annotations, structured output
  into records, token usage metadata — swapping Gemini for another model is a config change plus a new
  `ReviewModel` if needed.

---

## 9. Possible next steps

- **Multiple instances**: move the daily-limit counter to the database or Redis (atomic increment).
- **Flyway migrations** instead of `ddl-auto: update`; a cleanup job for old history.
- **Rate limiting** of dashboard requests per user.
- **Bring-your-own Gemini key** per installation (needs encrypted secret storage).
- **Retry/backoff** for GitHub rate limits and transient Gemini errors.
- **Evaluation set**: sample PRs with known bugs to measure review quality when changing prompts/models.
- **Suggested changes**: use GitHub's ```` ```suggestion ```` blocks so fixes can be applied in one click.
- **Multi-line comments** (`start_line` + `line`) for problems spanning several lines.
- **Streaming progress** to the UI during long reviews.
