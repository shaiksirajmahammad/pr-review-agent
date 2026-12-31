# PR Review Agent

An AI code reviewer for GitHub pull requests, built with **Spring Boot 4**, **Spring AI** and **Google Gemini**.

It reads a pull request's changes, lets the model pull in more context through tools, checks every
finding against the real diff, and posts a review on GitHub — a summary plus comments on the exact
lines, like a human reviewer. It can run on demand from a web UI or automatically from a GitHub webhook — and it can be deployed as a
**GitHub App** that anyone can install on their repositories in two clicks, without sharing a token.

## Features

- **Inline comments on the exact lines**, plus a summary with findings by severity
- **Structured output**: the model returns typed findings (`file`, `line`, `severity`, `message`, `suggestion`)
- **No made-up line numbers**: diffs are shown to the model with real line labels (`L12: +...`), and
  every finding is checked against the diff; anything off-diff goes in the summary instead
- **Tool calling**: the model can read whole files and search the repository for more context
- **Skips noise**: lock files, build output, minified/generated code, binaries, huge diffs
- **Large PRs** are reviewed in parts that fit the model, then combined
- **No duplicate comments** when a PR is reviewed again
- **Automatic reviews** via GitHub webhook (opened, new commits, reopened, ready for review),
  with signature checking, background processing and one-run-at-a-time per PR
- **GitHub App mode**: others click *Install*, pick repositories, and reviews are posted by
  `your-app[bot]`; short-lived per-installation tokens are created and cached automatically
- **Cost control**: daily review limit per account and an optional allow-list of accounts
- **Per-repo settings** in `.pr-review.yml`: turn off, ignore paths, minimum severity, team guidelines
- **Web UI** to preview a review before posting, and to browse every past review
- **Sign in with GitHub** for the dashboard: the app then issues its own JWT (HttpOnly cookie,
  or `Authorization: Bearer`), with **admin** (may post) and **viewer** (preview + history) roles
- **Review history** saved in a database (H2 file by default, PostgreSQL in production): every
  manual and automatic review with its findings; daily limits survive restarts
- **Preview mode**: generate a review without posting anything

## How it works

```mermaid
flowchart LR
    GH[GitHub] -- webhook --> WH[WebhookController]
    UI[Web UI] -- POST /review-agent --> RC[ReviewController]
    WH --> JR[ReviewJobRunner<br/>background queue]
    JR --> RS[ReviewService]
    RC --> RS
    RS -- PR, files, settings --> GC[GitHubClient]
    RS -- diffs in batches --> M[GeminiReviewModel]
    M -- tool calls --> T[ReviewTools<br/>getFileContent, searchCode]
    T --> GC
    M -- ReviewReport JSON --> RS
    RS -- check lines, dedupe --> V[FindingValidator]
    RS -- summary + inline comments --> GC
    GC --> GH
```

1. **Read** the pull request (head and base commits) and `.pr-review.yml` from the base branch.
2. **Filter** the changed files and split them into batches that fit the model.
3. **Review** each batch: the model gets the line-labeled diffs, may call tools, and returns a `ReviewReport`.
4. **Validate** findings against the diff, drop those below the minimum severity, skip lines already commented on.
5. **Post** one GitHub review pinned to the reviewed commit: the summary plus inline comments.

## Running it

### Requirements
- Java 21+
- A [Gemini API key](https://aistudio.google.com/apikey)
- A GitHub personal access token. Fine-grained: **Contents: read** and **Pull requests: read and write**
  on the repositories to review.

### Start

```bash
# Windows PowerShell: $env:GEMINI_API_KEY="..."; $env:GITHUB_TOKEN="..."
export GEMINI_API_KEY=your-gemini-key
export GITHUB_TOKEN=your-github-token
./mvnw spring-boot:run
```

Open **http://localhost:8080**, paste a pull request URL, and click **Run AI review**.
Leave "Post the review on GitHub" unticked to preview without posting.

### Configuration

| Environment variable | Purpose | Default |
|---|---|---|
| `GEMINI_API_KEY` | Gemini API key | required |
| `GITHUB_TOKEN` | Personal token used to read PRs and post reviews (personal mode) | required unless App mode |
| `GITHUB_APP_ID` | GitHub App ID — turns on App mode | none |
| `GITHUB_APP_PRIVATE_KEY_PATH` | Path to the App's `.pem` private key (or `GITHUB_APP_PRIVATE_KEY` with the PEM text) | none |
| `GEMINI_MODEL` | Gemini model name (pin a version for consistent results) | `gemini-flash-lite-latest` |
| `GITHUB_WEBHOOK_SECRET` | Secret for checking webhook signatures | none (token mode: not checked; App mode: webhooks refused) |
| `REVIEW_DAILY_LIMIT` | Automatic reviews per account per day (UTC); `0` = unlimited | `50` |
| `REVIEW_ALLOWED_ACCOUNTS` | Comma-separated users/orgs allowed automatic reviews; empty = all | empty |
| `REVIEW_MAX_CONCURRENT` | Automatic reviews running at once | `2` |
| `GITHUB_OAUTH_CLIENT_ID` / `GITHUB_OAUTH_CLIENT_SECRET` | Turns on "Sign in with GitHub" for the dashboard | none (local mode) |
| `APP_JWT_SECRET` | Key for signing the app's JWTs, 32+ characters | random (sign-outs on restart) |
| `APP_ADMINS` | GitHub usernames that are admins (may post reviews) | empty |
| `APP_VIEWERS` | GitHub usernames that are viewers; `*` = any GitHub user | empty |
| `JDBC_DATABASE_URL` | Database for the review history | `jdbc:h2:file:./data/pr-review-agent` |
| `DATABASE_USER` / `DATABASE_PASSWORD` | Database login | `sa` / empty |

### Dashboard security

- **Local mode** (no OAuth settings): the dashboard works only from the computer the app runs on,
  and you are admin there. Requests from other machines get `401`. Good for development.
- **Sign in with GitHub**: create an OAuth app on GitHub (*Settings → Developer settings → OAuth Apps*,
  or use your GitHub App's client ID/secret) with the callback URL
  `https://<your-host>/login/oauth2/code/github`, then set `GITHUB_OAUTH_CLIENT_ID`,
  `GITHUB_OAUTH_CLIENT_SECRET`, `APP_JWT_SECRET` and `APP_ADMINS`. After GitHub confirms who you are,
  the app gives you a JWT valid for 8 hours. Users not in `APP_ADMINS`/`APP_VIEWERS` are refused.

| Role | Can |
|---|---|
| viewer | see changed files, run preview reviews, browse the history |
| admin | everything a viewer can, plus post reviews on GitHub |

The webhook endpoint stays public: it is protected by its HMAC signature instead.

### Docker

```bash
docker build -t pr-review-agent .
docker run -p 8080:8080 -v pr-review-data:/app/data -e GEMINI_API_KEY=... -e GITHUB_TOKEN=... pr-review-agent
```

The volume keeps the review history between container restarts.

## Let others use it: deploy as a GitHub App

With a GitHub App, people install your reviewer on their repositories — nobody shares a token, and
reviews are posted by a bot account (`your-app[bot]`).

1. **Deploy** the app somewhere public (Render, Railway, Fly.io, a VPS — the Dockerfile works anywhere)
   and note its URL, e.g. `https://reviewer.example.com`.
2. **Create the GitHub App**: GitHub → *Settings → Developer settings → GitHub Apps → New GitHub App*
   - Homepage URL: your deployment URL
   - Webhook URL: `https://reviewer.example.com/webhook/github`
   - Webhook secret: a random string (also set as `GITHUB_WEBHOOK_SECRET`)
   - Repository permissions: **Contents: Read-only**, **Pull requests: Read and write**
     (Metadata: Read-only is added automatically)
   - Subscribe to events: **Pull request**
   - Where can it be installed: *Any account* (to let others install it) or *Only on this account*
3. **Generate a private key** on the App's page (downloads a `.pem` file) and note the **App ID**.
4. **Configure the deployment** with `GITHUB_APP_ID`, `GITHUB_APP_PRIVATE_KEY_PATH` (or
   `GITHUB_APP_PRIVATE_KEY`), `GITHUB_WEBHOOK_SECRET`, `GEMINI_API_KEY`, and limits such as
   `REVIEW_DAILY_LIMIT=20`. With Docker, mount the key:
   `docker run -v /path/app.pem:/keys/app.pem:ro -e GITHUB_APP_PRIVATE_KEY_PATH=/keys/app.pem ...`
5. **Share the install link**: `https://github.com/apps/<your-app-name>/installations/new`.
   Anyone who installs it gets reviews on their pull requests automatically.

All installations use **your Gemini key**, so keep `REVIEW_DAILY_LIMIT` (and optionally
`REVIEW_ALLOWED_ACCOUNTS`) set. When an account hits its limit, the PR gets a one-time notice and reviews
resume the next day (UTC). The dashboard is meant for you, the operator: turn on
"Sign in with GitHub" (see [Dashboard security](#dashboard-security)) to use it on a public server.

## Automatic reviews for your own repos (repository webhook)

Without a GitHub App, you can review your own repositories with a personal token and a repository webhook:

1. Expose the app to the internet. For local testing, a tunnel works, e.g. `ngrok http 8080`.
2. In the repository: **Settings → Webhooks → Add webhook**
   - Payload URL: `https://<your-host>/webhook/github`
   - Content type: `application/json`
   - Secret: a random string; set the same value as `GITHUB_WEBHOOK_SECRET`
   - Events: **Let me select individual events → Pull requests**
3. Open a pull request. The review appears within a minute or two; progress shows under
   **Automatic reviews** in the UI.

## Per-repository settings

Add `.pr-review.yml` to the repository's default branch. See [docs/example.pr-review.yml](docs/example.pr-review.yml).

```yaml
enabled: true
minSeverity: major          # critical | major | minor
ignore:
  - "docs/**"
instructions: |
  We return Optional instead of null from service methods.
```

## API

| Method | Path | Description |
|---|---|---|
| `GET` | `/review?owner=&repo=&pr=` | Changed files and their diffs |
| `POST` | `/review-agent?owner=&repo=&pr=&post=true` | Review a PR; `post=false` previews without posting |
| `GET` | `/reviews/recent` | GitHub mode, today's usage and reviews running now |
| `GET` | `/reviews/history?owner=&repo=&limit=` | Saved reviews, newest first (owner/repo optional) |
| `GET` | `/reviews/{id}` | One saved review with all findings |
| `GET` | `/api/me` | Who is signed in, roles, sign-in URL (public) |
| `POST` | `/auth/logout` | Signs out (deletes the cookie) |
| `POST` | `/webhook/github` | GitHub webhook receiver (public, signature-checked) |

`/review`, `/review-agent` and `/reviews/**` need the viewer role; `post=true` needs admin.
Scripts can send the JWT as `Authorization: Bearer <token>`.

Errors are returned as JSON problem details, e.g. `{"status":502,"detail":"GitHub API returned 404: ..."}`.

## Project structure

```
src/main/java/com/siraj/pr_review_agent/
├── github/    GitHub REST client, authentication (personal token / GitHub App), diff parsing
├── history/   saved reviews (JPA entities, repository, ReviewHistory service)
├── security/  Sign in with GitHub, JWT issuing/checking, roles, local mode
├── review/    the review flow: service, model, prompts, tools, filtering, validation, formatting
├── web/       REST endpoints for the UI, error handling
└── webhook/   webhook receiver, signature check, background job runner, daily limits
src/main/resources/static/index.html   the web UI
```

## Tests

```bash
./mvnw test
```

76 tests cover diff parsing and line labels, the GitHub client (against a mock server), GitHub App
authentication (JWT signing, PKCS#1 keys, token caching and renewal), file filtering, finding validation,
repository settings, the full review flow with a fake model, webhook signatures and event handling, the
background job runner, the daily limits (including after a restart), the review history (real H2
database), JWT issuing/expiry/tampering, the GitHub sign-in handler, and the access rules in both
local and GitHub-login mode.

## Limitations

- JWTs can't be revoked before they expire (8 hours); signing out deletes the cookie, and removing
  someone from `APP_ADMINS`/`APP_VIEWERS` takes effect at their next sign-in.
- Daily limits are counted in memory (loaded from the history at startup), so the app is meant to
  run as a single instance.
- `searchCode` uses GitHub code search, which only covers the default branch.
- AI reviews can be wrong. Treat findings as suggestions.
