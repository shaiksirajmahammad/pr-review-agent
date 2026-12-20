# PR Review Agent

An AI code reviewer for GitHub pull requests, built with **Spring Boot 4**, **Spring AI** and **Google Gemini**.

It reads a pull request's changes, lets the model pull in more context through tools, checks every
finding against the real diff, and posts a review on GitHub — a summary plus comments on the exact
lines, like a human reviewer. It can run on demand from a web UI or automatically from a GitHub webhook.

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
- **Per-repo settings** in `.pr-review.yml`: turn off, ignore paths, minimum severity, team guidelines
- **Web UI** to preview a review before posting, and to see recent automatic reviews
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
| `GITHUB_TOKEN` | GitHub token used to read PRs and post reviews | required |
| `GEMINI_MODEL` | Gemini model name (pin a version for consistent results) | `gemini-flash-lite-latest` |
| `GITHUB_WEBHOOK_SECRET` | Secret for checking webhook signatures | none (not checked) |
| `REVIEW_MAX_CONCURRENT` | Automatic reviews running at once | `2` |

### Docker

```bash
docker build -t pr-review-agent .
docker run -p 8080:8080 -e GEMINI_API_KEY=... -e GITHUB_TOKEN=... pr-review-agent
```

## Automatic reviews (GitHub webhook)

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
| `GET` | `/reviews/recent` | Running and recent webhook-triggered reviews |
| `POST` | `/webhook/github` | GitHub webhook receiver |

Errors are returned as JSON problem details, e.g. `{"status":502,"detail":"GitHub API returned 404: ..."}`.

## Project structure

```
src/main/java/com/siraj/pr_review_agent/
├── github/    GitHub REST client, diff parsing, GitHub data types
├── review/    the review flow: service, model, prompts, tools, filtering, validation, formatting
├── web/       REST endpoints for the UI, error handling
└── webhook/   webhook receiver, signature check, background job runner
src/main/resources/static/index.html   the web UI
```

## Tests

```bash
./mvnw test
```

38 tests cover diff parsing and line labels, the GitHub client (against a mock server), file filtering,
finding validation, repository settings, the full review flow with a fake model, webhook signatures and
event handling, and the background job runner.

## Limitations

- The app has no login: run it locally or on a private network. Add authentication before exposing the UI.
- `searchCode` uses GitHub code search, which only covers the default branch.
- Background review history is kept in memory and resets on restart.
- AI reviews can be wrong. Treat findings as suggestions.
