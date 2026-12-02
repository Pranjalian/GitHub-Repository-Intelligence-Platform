# GitHub Repository Intelligence Platform

Evidence-backed analysis of public GitHub repositories. Submit a public repository URL and get a commit-scoped report: technologies, structure, dependencies, code quality, secrets and security rules, tests and (real) coverage, plus an honest capability matrix that says what the platform could not analyze and why. For Java/Spring Boot it also discovers the **architecture**: layers, REST endpoints with request/response types, JPA entities and relationships, dependency injection chains, Maven module dependencies, dependency cycles and design-pattern candidates, with Mermaid diagrams. It is deterministic: **no AI and no AI key are needed**, and no code from the analyzed repository is ever executed. Optionally (MVP 3), an AI provider you configure (hosted Gemini, the project default, or OpenRouter after you acknowledge their data handling, or a local Ollama) can **explain** classes, methods and findings, suggest refactorings and summarise modules and technical debt; every answer is marked AI-generated and lists the evidence it was given. MVP 4 adds **code search** that needs no model (exact symbol lookup and full-text search in one commit) and optional **repository Q&A**: answers grounded in retrieved code with source links, or an explicit "not enough evidence". MVP 5 adds **change-impact analysis**: pick a class or method and see which callers, endpoints, entities, modules and tests may be affected, from the dependency graph of the parsed code (never from a model), with a transparent heuristic risk score and an explicit list of what the analysis cannot see. MVP 6 adds read-only **agentic investigations**: specialist reviewers that run deterministic tools over the stored results, rank the findings with a transparent 100-point model and keep a hash-chained audit trail. An optional **Email SARIF** feature sends the SARIF export through a Gmail MCP server. MVP 8 adds an optional **server-enforced login** (one operator account, an `HttpOnly` session cookie, CSRF protection and login throttling) so the app can be deployed publicly. MVP 7 is a **UI redesign**: the whole interface was rebuilt from the Google Stitch designs (dark and light themes, a navigation shell, a findings inspector, themed architecture diagrams, designed loading, empty, error and "not supported" states) without changing what any analyzer, search or impact rule does.

See [docs/](docs/) for the [problem statement](docs/problemStatement.md), [architecture](docs/architecture.md), [implementation plan](docs/implementationPlan.md), [MVP overview](docs/mvp-overview.md) and the completion reports for [MVP 0](docs/mvp0-completion-report.md), [MVP 1](docs/mvp1-completion-report.md), [MVP 2](docs/mvp2-completion-report.md), [MVP 3](docs/mvp3-completion-report.md), [MVP 4](docs/mvp4-completion-report.md), [MVP 5](docs/mvp5-completion-report.md), [MVP 6](docs/mvp6-completion-report.md) (agentic investigations), [MVP 7](docs/mvp7-completion-report.md) (the UI redesign) and [MVP 8](docs/mvp8-completion-report.md) (login). Deployment is in [docs/deployment-plan.md](docs/deployment-plan.md); the email feature's server contract is in [docs/mcp-email-attachment-contract.md](docs/mcp-email-attachment-contract.md).

> **Open by default, login when you need it.** With `AUTH_ENABLED=false` (the default) there is no login and the stack is for local use only: ports are bound to `127.0.0.1`. **Never expose an instance with `AUTH_ENABLED=false` to a network.** With `AUTH_ENABLED=true` (MVP 8) the backend rejects every `/api/**` call that has no signed-in session; see [Authentication](#authentication-mvp-8) and the Railway/Vercel plan in [docs/deployment-plan.md](docs/deployment-plan.md).

## Repository layout

| Path | What it holds |
|---|---|
| `backend/` | Spring Boot 4 / Java 25 API (`com.repointelligence`): `repository` (submission, GitHub client, ingestion), `analysis` (analyzers, runs, capability matrix, live log), `architecture` (Spring/JPA/Maven discovery), `ai` (providers, gateway, prompts), `rag` (index, search, Q&A), `impact`, `agent` (investigations), `report` (reports, SARIF export and email), `config`, `common`. Flyway migrations in `src/main/resources/db/migration/` |
| `frontend/` | React 19 + Vite + Tailwind 4 UI (`src/pages`, `components`, `api`, `hooks`, `routes`), nginx config for Docker, `vercel.json`, Playwright browser checks in `e2e/` |
| `db/` | Dockerfile for PostgreSQL 16 with pgvector |
| `scripts/db/` | `create-dev-db.sql` for a native PostgreSQL |
| `docs/` | Problem statement, architecture, plan, MVP reports, deployment plan, screenshots |
| `stitch_repointel_ui_platform/` | Google Stitch design exports (PNGs and `DESIGN.md`) the UI was rebuilt from |
| `compose.yaml`, `.env.example` | Docker Compose stack and every environment variable with its default |
| `.github/workflows/` | `ci.yml` (tests and image builds) and `browser-check.yml` (optional Playwright run) |
| `.claude/agents/` | The `mvp-executor` Claude Code agent |

## Prerequisites

- **To run with Docker (recommended):** Docker Desktop (or Docker Engine) with Docker Compose v2. Nothing else.
- **To build, test or run without Docker:** JDK 25 (`JAVA_HOME` must point to it; Maven uses `JAVA_HOME`, not `PATH`), Node.js 22+ and pnpm. Optional: native PostgreSQL 16+ if you want data to persist between runs.
- Docker is **not** required for building or testing; CI runs the tests without it.

Maven itself is not needed; use the wrapper (`mvnw` / `mvnw.cmd`) in `backend/`.

## Run with Docker (recommended)

From the repository root:

```sh
cp .env.example .env          # then set GITHUB_TOKEN in .env (optional, strongly recommended)
docker compose up --build     # first build takes a few minutes
```

Open http://localhost:5173 when all three services are healthy (`docker compose ps`). The API is on http://localhost:8080 (Swagger UI at http://localhost:8080/swagger-ui.html).

| Command | What it does |
|---|---|
| `docker compose up --build -d` | Start in the background (rebuild after code changes) |
| `docker compose ps` | Service status and health |
| `docker compose logs -f backend` | Follow backend logs |
| `docker compose down` | Stop; **keeps** the database and workspace volumes |
| `docker compose down -v` | Stop and **delete** all analysis data |
| `docker compose up -d postgres` | Database only, for `mvnw spring-boot:run` + `pnpm dev` with hot reload (no native PostgreSQL needed) |

What runs: `postgres` (PostgreSQL 16, data in the `pgdata` volume), `backend` (Spring Boot on JRE 25, with a pinned Semgrep CLI so the Semgrep analyzer is available) and `frontend` (the built UI on nginx, which proxies `/api` to the backend). Containers run as non-root users, and every port is bound to `127.0.0.1` only, because the default configuration has no login (see Authentication to turn it on). Analyzed repository code is still never executed.

Host ports can be changed with `POSTGRES_PORT`, `BACKEND_PORT` and `FRONTEND_PORT` in `.env`.

## How to analyze a repository

1. Start the app (with Docker above, or the backend and frontend separately below), open http://localhost:5173 and choose **Add Repository**.
2. Paste a public GitHub URL (for example `https://github.com/spring-projects/spring-petclinic`, optionally `/tree/<branch>`) and press **Analyze**. Tick *Force full rescan* to re-analyze a commit that was already analyzed.
3. Watch the progress page, then read the report: Overview (technologies, structure, capability matrix, limitations), Dependencies, Code Quality, Security, Tests & Coverage and, for Java/Spring Boot, Architecture. Use the snapshot selector to switch between analyzed commits.
4. The architecture also has its own page: `/repositories/{id}/arch?snapshot={snapshotId}` (link from the Architecture tab). Every statement shows its confidence (*Detected*, *Likely*, *Possible*) and how it was found; relationships to code outside the repository are labelled *unresolved*, never guessed.

5. Optional AI insights: with AI configured (below), use **AI** next to a class on the architecture page (explain the class, suggest refactorings, explain a method), **Explain this finding** in a finding's detail panel, **Summarize technical debt** on the Code Quality tab and **Summarize module** on the Overview tab. **AI Settings** (`/settings/ai`) shows providers, health, data handling, limits and usage.

6. **Live log, export and removal.** While a run is active the progress page shows a *Live log* (phases and one line per analyzer with status, duration and counts; secrets removed, nothing raw from the tools; `GET /api/v1/analysis-runs/{runId}/events`, Server-Sent Events, kept in memory only). After the run the Overview keeps it as a collapsible **Run log**, open by itself right after you press Analyze and replaying the whole log, so it can still be read once the progress panel is gone. Every findings list has **Export SARIF** (a SARIF 2.1.0 file of the findings matching the current filters, for GitHub code scanning or an IDE; `GET .../snapshots/{snapshotId}/findings/export`), and the Security tab can filter by **OWASP Top 10** (CWE and OWASP tags are mapped by this platform from the rule, not reported by the scanner). **Remove** on a dashboard row erases everything this platform stored for that repository (snapshots, results, search index, AI answers, conversations, investigations, extracted files; `DELETE /api/v1/repositories/{id}`) after you type its name; it refuses while work for it is still running and never touches GitHub.

API documentation: http://localhost:8080/swagger-ui.html. Flow: `POST /api/v1/repositories/analyze` returns a run id; poll `GET /api/v1/analysis-runs/{runId}`; read `GET /api/v1/repositories/{repositoryId}/reports/{snapshotId}` and the findings, dependencies, tests, coverage and architecture endpoints under `/snapshots/{snapshotId}/`. MVP 3 adds `GET .../snapshots/{snapshotId}/symbols/{symbolId}` (a type with its members), `POST .../snapshots/{snapshotId}/insights` (`{type, targetId, provider?}`; types `EXPLAIN_CLASS`, `EXPLAIN_METHOD`, `EXPLAIN_FINDING`, `SUGGEST_REFACTORING`, `SUMMARIZE_MODULE`, `TECH_DEBT_SUMMARY`), `GET /api/v1/ai/providers` and `GET /api/v1/ai/usage`. With AI disabled the insight endpoint answers `200` with `status: UNAVAILABLE` and a reason. MVP 4 adds `POST`/`GET .../snapshots/{snapshotId}/index` (index job and state), `GET .../snapshots/{snapshotId}/search?q=&type=symbol|text&language=&module=&fileType=&limit=` and `POST .../snapshots/{snapshotId}/questions` (`{question, conversationId?, provider?}`; statuses `OK`, `INSUFFICIENT_EVIDENCE`, `NOT_INDEXED`, `UNAVAILABLE` with deterministic `searchResults`, `SKIPPED`, `RATE_LIMITED`, `TIMEOUT`, `INVALID_OUTPUT`, `ERROR`). MVP 7 adds `GET /api/v1/repositories/stats` (dashboard tiles: repositories analyzed, indexed for search, open findings or `null`, active runs), a `summary` on every repository in `GET /api/v1/repositories` and `GET .../{repositoryId}` (primary language, frameworks, dependency count, findings by severity with `null` for not analyzed, index state, run status and duration; `null` until a run has completed), `run.durationMs`, `run.analyzerSetHash` and `dependencyCount` on the report, `reason` on each analyzer execution of a run, and the `analyzer` and `q` filters on `GET .../snapshots/{snapshotId}/findings`. MVP 5 adds `GET .../snapshots/{snapshotId}/impact-analysis/symbols?q=` (the deterministic symbol picker), `POST .../snapshots/{snapshotId}/impact-analysis` (`{targetSymbolId, depth?, changeDescription?, includeAiSummary?, provider?}`: affected components with confidence and evidence, endpoints, related entities and repositories, modules, tests, regression areas, risk factors, limitations, a Mermaid chain; `aiSummary` only when asked and clearly marked) and `POST .../snapshots/{snapshotId}/impact-analysis/suggestions` (`{changeDescription}`, AI only: proposes symbols that exist in the snapshot, `UNAVAILABLE` without AI).

## The interface (MVP 7)

The UI follows the Stitch designs in `stitch_repointel_ui_platform/` (source of truth: the PNGs and `DESIGN.md`; the exported `code.html` files are never used, because they load fonts and scripts from CDNs that the CSP blocks). Tokens, components and states are rebuilt in React and Tailwind 4.

| Screen | Route | Notes |
|---|---|---|
| Repositories dashboard | `/` | KPI tiles, rows with language, SHA, run status, findings by severity and index state; filters; Retry for failed runs |
| Add Repository | `/repositories/new` | example chips, force-rescan, inline validation; `?example=owner/name` prefills |
| Analysis progress | shown on the report route while a run is active | stepper, analyzer table with reasons, elapsed time, cancel, failed / cancelled / rate-limited variants |
| Report (Overview, Dependencies, Code Quality, Security, Tests & Coverage, Architecture) | `/repositories/:id?tab=...&snapshot=...` | the tabs are the sidebar's *Diagnostics* group; old URLs still work |
| Architecture | `/repositories/:id/arch` | pan / zoom / full-screen diagram cards that follow the theme |
| Code Search, Ask, Impact Analysis | `/repositories/:id/search`, `/qa`, `/impact` | filters and the query live in the URL |
| AI Settings | `/settings/ai` | read-only limits, health re-check, the real environment variable names |
| Investigations | `/repositories/:id/investigations`, `/investigations/:id`, `/investigations/:id/audit` | start cards with the configured budgets, history of the commit, live progress with Cancel, the consolidated report and the hash-chained audit trail (MVP 6) |

- **Themes.** `light`, `dark` (default) or `system`, from the toggle in the header; the choice is kept in this browser and applied before the first paint. Text, badge and chip colours are checked against WCAG AA by `frontend/src/styles/contrast.test.ts`; where `DESIGN.md` failed that check (muted text, light-theme semantic colours) the values were adjusted and the changes are listed in the MVP 7 completion report.
- **Fonts and icons are self-hosted.** Geist and JetBrains Mono are bundled from `@fontsource-variable/*` (SIL Open Font License 1.1, which allows bundling and redistribution) and served from the app's own origin; icons are inline SVG. The nginx Content-Security-Policy is unchanged and the build is scanned for external hosts (`frontend/src/test/bundle.test.ts`). Material Symbols is not used.
- **Honesty rules still apply to every screen.** "Not analyzed", "Not supported", "Not checked" and "Unavailable" are neutral, deliberate states with a reason, never zeros and never red. AI text appears only on the violet AI surface with the AI-generated badge, the provider and model, and its evidence. There is no invented telemetry: the designs' "daemon", "SQLite", per-file parse counts, health scores and similar elements were dropped (the list is in the completion report).
- **Screenshots** (taken from the built app with `pnpm e2e` and `E2E_SCREENSHOTS`): [dashboard](docs/screenshots/dark-dashboard.png), [findings with the inspector drawer](docs/screenshots/dark-tab-code-quality.png), [impact analysis](docs/screenshots/dark-impact.png), [AI settings](docs/screenshots/dark-ai-settings.png) and the [overview in the light theme](docs/screenshots/light-overview.png).
- **Dev component sheet.** `pnpm dev` also serves `/dev/components`, every primitive in every state in both themes (not in the production build).
- **Browser check (optional).** `pnpm e2e` (after `npx playwright install chromium`) opens the main screens in both themes against a running stack (`E2E_BASE_URL`, default http://localhost:5173) and fails on console errors, CSP violations, requests to other origins and unrendered diagrams. It also covers the AI pages' browser path (the model is stubbed, no quota used; `E2E_AI_LIVE=1` makes one real call), the live log, and the responsive layout at 1440, 1024 and 390 px. Files run one after another because they share the stack. **Screenshot comparison** (`E2E_VISUAL=1`, `e2e/visual.spec.ts`) keeps one baseline per platform; the baselines that count are the Linux ones made by CI. It is not part of `pnpm test` or the main CI jobs; `.github/workflows/browser-check.yml` runs it against Docker Compose on pull requests that touch the app, every Monday and on demand (not yet run in Actions; to create the Linux baselines run it from the Actions tab with *update_baselines* ticked, download the artifact and commit it to `frontend/e2e/__screenshots__/`).

## GitHub token

Set `GITHUB_TOKEN` to a **fine-grained token with read-only access to public repositories** (no scopes needed for public data). Without it GitHub allows only 60 API requests per hour per IP; with it, 5,000. The token is sent only to GitHub (`api.github.com`, `codeload.github.com`), never logged, and redacted from logs and reports.

## Optional tools and features

- **Semgrep** (security rules for Java). Already included in the Docker backend image. Otherwise not required: if the `semgrep` CLI is not found the analyzer is reported as *Unavailable* with the reason, and everything else still runs. Install natively (`pip install semgrep`; on Windows run it through WSL if native support is insufficient) or point to it with `analysis.analyzers.semgrep-security-analyzer.options.command`. Rules are vendored in `backend/src/main/resources/semgrep-rules/`; nothing is downloaded at runtime and metrics are off.
- **OSV.dev vulnerability lookup** for dependencies. Off by default (`analysis.vulnerabilities.osv.enabled=false`) because it needs outbound network access. When off, every dependency shows *Not checked*, which never means "no known vulnerabilities". When on, only package names and versions are sent, and only for dependencies with a concrete resolved version.

## AI insights (optional)

AI is **off by default** and nothing in the platform needs it. With `AI_ENABLED=false` no provider client is created, nothing is sent anywhere, and every AI button says why it is unavailable.

> **This project uses Gemini, not Ollama, including for local development.** `AI_DEFAULT_PROVIDER` defaults to `gemini`, and the author's own `.env` uses a Gemini API key. Ollama is still supported as an alternative (below) but is not the default and is not what the sample data, screenshots or deployment plan assume. AI stays **off** until you set `AI_ENABLED=true`, enable the Gemini provider and acknowledge its data handling (see "Hosted: Gemini" below).

**What is sent.** Only bounded evidence for one request: the target's declaration (from the parser), its source excerpt (at most `ai.source.max-lines` lines), directly related types (declarations only), findings in range, or deduplicated findings for the debt summary. Never the whole repository. Before anything is hashed, cached or sent, lines with a possible secret are withheld (stored secret findings, the secret scanner's rules on every line, whole PEM private-key blocks) and `SecretRedactor` masks the rest. Repository text is placed in delimited data blocks after a fixed system prompt that tells the model it is untrusted data. Answers must match the template's JSON schema; anything else is shown as *invalid output*, never displayed.

**Local alternative (private code that must not leave your machine): Ollama.** Not the project default. Install Ollama, `ollama pull <model>`, then in `.env`:

```sh
AI_ENABLED=true
AI_PROVIDERS_OLLAMA_ENABLED=true
OLLAMA_CHAT_MODEL=<model>        # e.g. the model you pulled; nothing is assumed
# outside Docker only: OLLAMA_BASE_URL=http://localhost:11434 (Docker uses http://host.docker.internal:11434)
```

**Hosted: Gemini (the default provider here) or OpenRouter.** First read the provider's **current** terms, quotas, pricing and data-use policy: free tiers and model lists change, and nothing here assumes a model is free. Excerpts (secrets scrubbed) are sent to the provider, so a hosted provider is only used after you acknowledge that:

```sh
AI_ENABLED=true
AI_DEFAULT_PROVIDER=gemini                     # the default; or openrouter / ollama
AI_PROVIDERS_GEMINI_ENABLED=true
GEMINI_API_KEY=...                             # .env only; never commit it
GEMINI_CHAT_MODEL=<model id>                   # list the ids your key can use: GET /v1beta/models
GEMINI_THINKING_LEVEL=low                      # default; empty = not sent (for models that reject it)
AI_PROVIDERS_GEMINI_DATA_HANDLING_ACKNOWLEDGED=true
# OpenRouter: AI_PROVIDERS_OPENROUTER_ENABLED, OPENROUTER_API_KEY, OPENROUTER_CHAT_MODEL,
#             AI_PROVIDERS_OPENROUTER_DATA_HANDLING_ACKNOWLEDGED
```

Then `docker compose up -d` (recreates the backend). Check `/settings/ai`: the provider should be *active* and *up*.

**Gemini thinking.** Gemini models think before answering, and thinking tokens count against the same output limit as the answer (and are billed as output). The adapter therefore sends `thinkingConfig.thinkingLevel` (`GEMINI_THINKING_LEVEL`, default `low`) and adds a 2048-token thinking allowance on top of each answer's limit. Without this, a summary could spend its whole limit thinking and be cut off (`INVALID_OUTPUT`, now reported as "stopped at the output limit"). Very new models can also be overloaded on free keys (timeouts, HTTP 503): if a model keeps timing out, pick an older stable one.

**Rules the router enforces.** The order is the user's preferred provider (stored per browser on the AI settings page), else `ai.features.<feature>.provider`, else `ai.default-provider`, then `ai.fallback-providers`. A hosted provider is never used without its acknowledgement and only for public repositories (`ai.allow-hosted-for-private-repositories=false`), so a local provider is never silently replaced by a hosted one. Rate-limited providers are skipped until their reset time (no retry storm); timeouts and 4xx are never retried, connection errors and 5xx at most `ai.limits.max-retries` times.

**Limits and accounting.** `ai.limits.max-input-tokens` (12000, estimated at `ai.token-estimate.chars-per-token`), `max-output-tokens` (1500, `AI_MAX_OUTPUT_TOKENS`; an upper bound for the visible answer, each prompt template has its own lower limit and the smaller applies), `max-calls-per-analysis` (10 provider calls per analysis run, `AI_MAX_CALLS_PER_ANALYSIS`; cached answers are free and still served), `timeout-seconds` (60, `AI_TIMEOUT_SECONDS`; keep it well below the frontend nginx `proxy_read_timeout` of 120 s), `max-retries` (1). Only validated answers are cached; timeouts and invalid answers are not, so a retry after a failure calls the provider again. Answers are cached for `ai.cache.ttl` (7 days) per provider, model, prompt version, commit and prompt. Every call and cache hit is recorded (`/api/v1/ai/usage`): provider-reported tokens are kept apart from estimates, and cost is shown only when you set `input-price-per-million-tokens` and `output-price-per-million-tokens` for the provider.

**Source for insights.** The extracted source is normally deleted after an analysis. An insight that needs code rebuilds the workspace once from the commit's tarball (one GitHub request), and the regular sweep removes it again (within `repository.workspace.sweep-interval`). Set `ai.source.allow-download=false` to use parser facts only.

## Search and Q&A (MVP 4)

Open a repository and choose **Search code** or **Ask a question** (routes `/repositories/:id/search` and `/repositories/:id/qa`).

- **Symbol search** works right after the analysis and needs nothing else: an exact identifier (`OwnerController`, `Owner.getPets`, `org.x.Owner#getPets`), looked up in the MVP 2 symbol graph (Java). No prefix or fuzzy matching.
- **Index this snapshot** (button on both pages, or `POST /api/v1/repositories/{id}/snapshots/{snapshotId}/index`) builds the snapshot's search index: text files are secret-scrubbed exactly like AI prompts, then split into Java class and method chunks (with Javadoc; test sources too), YAML and properties sections, Markdown sections, or labelled 60-line windows for other languages. Lockfiles, minified files and files over 256 KB are skipped and reported. It needs no AI and runs on its own thread, separate from analyses. If the extracted source was already deleted, it is rebuilt once from the commit's tarball (one GitHub request) and removed again afterwards.
- **While an index job runs** (embedding is part of the job), a notice on Ask and Code Search says what is blocked and what still works, and, when embeddings are paced (`AI_EMBEDDING_BATCH_INTERVAL`), how long to expect (an upper bound for the embeddings still missing, counted down from the start of the job; a re-index of unchanged code says the embeddings are already stored). Ask is disabled (question box, examples and button) until the job has finished, because it needs the embeddings. **Text search does not use embeddings**, so it opens as soon as the job has split the files into chunks (a few seconds), long before the embeddings are done; until then Code Search works as Symbol search (Java and Spring code only) and returns to your chosen type afterwards. A short "Index ready" message appears when the whole job ends. You can leave the page: the job runs on the server. If embeddings stop part way (*PARTIAL*, for example a hosted quota), the keyword and symbol index is complete and **Index** again continues with the missing embeddings.
- **Text search** (after indexing): every word must match; identifiers also match by their camelCase parts (`findByLastName` matches *last name*). Filters: language, module, file type (the language and module lists show what the index actually contains, with counts, once the snapshot is indexed; `GET .../search/facets`). It is keyword-only; semantic matching is used by Ask (Q&A) retrieval, not by this page.
- **Semantic search** needs an embedding model, configured separately from the chat model. With AI enabled and Ollama: `ollama pull nomic-embed-text`, then `OLLAMA_EMBEDDING_MODEL=nomic-embed-text` (any Ollama embedding model works; nothing is assumed). Gemini: `AI_EMBEDDING_PROVIDER=gemini`, `GEMINI_EMBEDDING_MODEL=<model id>` and the Gemini acknowledgement. Embeddings are stored per content hash, model and model version (the Ollama digest, Gemini's model version), so a new commit only embeds changed chunks, and changing the model creates new vectors without touching the old ones. There is no fallback between embedding providers: vectors of different models are not comparable. **Free hosted quotas:** the Gemini free tier allows about 100 requests and 30K tokens a minute for embeddings (check Google AI Studio for your project), so a large index stops as *PARTIAL* ("HTTP 429"). Set `AI_EMBEDDING_BATCH_INTERVAL=PT12S` (about 75 chunks a minute, which also leaves room for query embeddings during Q&A); a batch that still gets a 429 is retried after the provider's wait (`AI_EMBEDDING_RATE_LIMIT_RETRIES`, default 3), and a wait of hours (a daily quota) stops the job instead. Embedding limits are tracked separately from chat limits, so an embedding 429 does not pause chat answers. If a job still ends *PARTIAL*, **Index** again: stored embeddings are reused. The Docker database includes **pgvector** (`db/Dockerfile`); elsewhere vectors are ranked in the application (`RAG_VECTOR_STORE=auto|pgvector|in-process`).
- **Q&A**: the question is answered from the top chunks of a hybrid retrieval (keyword, symbol and semantic results, fused with reciprocal rank fusion). The prompt goes through the same AI gateway as insights (secret scrub, token budget, cache, schema validation, usage record) with its own budget of `RAG_MAX_QUESTIONS_PER_SNAPSHOT` (50) provider calls per snapshot. Every citation in the answer is checked against the chunks that were actually sent; unknown ones are removed and reported, and an answer that cites no retrieved chunk is not shown as grounded. When nothing relevant is found, or the model says the evidence is insufficient, the answer says so and lists what was searched. Follow-ups see only a summary of the last three turns. Without a model, the answer is *AI unavailable* plus deterministic search results for the question's words.

## Impact analysis (MVP 5)

Open a repository and choose **Impact analysis** (route `/repositories/:id/impact`). Find a class or method by name (the picker is a plain database search, no AI), choose a depth and press **Analyze impact**.

- The result comes from the stored AST graph (MVP 2 symbols and edges) and from what the tests name (`test_reference`, filled by the Java test analyzer): direct and indirect callers to the chosen depth, REST endpoints whose handler reaches the target, repositories and entities connected to it, Maven modules that contain or depend on it, tests, and suggested regression areas. Every entry says how it was reached and carries a confidence: **Detected** (every hop is a resolved call, injection or inheritance edge), **Likely** (type use only, naming convention) or **Possible** (dynamic dispatch, ambiguous overloads, a test that only names the type).
- The **heuristic risk score** adds six visible factors (depth, number of dependents, public API exposure, security findings on the path, test presence, measured coverage) out of 100. It ranks changes; it is not a probability.
- The **limitations** list states what is not seen: reflection, runtime wiring, generated code, framework-invoked callers, calls with an unknown receiver type, unresolved or ambiguous relationships (with counts for the snapshot).
- Optional AI (never needed): a change description can be turned into suggested symbols (you confirm one), and **Analyze and summarize with AI** adds a clearly marked summary of the result. The graph result is identical with AI off.
- Snapshots analysed before MVP 5 have no test references: re-run the analysis with *Force full rescan* to link tests to the code they call (the page says so).

## Agentic investigations (MVP 6)

Open a repository and choose **Investigations** (`/repositories/:id/investigations`). Two types: **Top Risks** (architecture, code quality, security, impact) and **Full Review** (all eight specialists). A run is read-only and works without AI.

- **Flow.** Confirm scope (repository, commit, pinned analysis run), run the specialists one after another (deterministic tools first, then at most one bounded AI interpretation each), correlate and dedupe findings by fingerprint, rank them with a transparent 100-point model (severity, confidence, recurrence, corroboration, exposure, blast radius, test gap; every factor is shown), optionally one AI synthesis, then the report with uncertainty and suggested commands (shown, never executed).
- **Guardrails.** Tool authorization is code (`AgentToolRegistry`: a per-role allowlist, argument patterns, read-only tools only). A model never chooses tools: its up-to-two follow-up proposals are checked against the allowlist and refused ones are recorded as `REJECTED`. Repository text reaches a model only as delimited, secret-scrubbed data blocks. Budgets per run: AI calls, tokens, tool invocations and wall-clock time; reaching one gives status *Budget reached* and a partial report. Cancel stops before the next step.
- **Audit trail.** Every step (inputs, output, evidence, tokens, prompt hash) is stored secret-redacted and chained: `record_hash = SHA-256(canonical step + previous hash)`, plus a `ledger_hash` when the run ends; `chainVerified` is recomputed on every read. It is tamper evidence, not a signature. Export as JSON or CSV.
- **Honest statuses.** A specialist is PASS, ATTENTION, N ISSUES, UNAVAILABLE (its data was not analyzed, never "0") or SKIPPED. Vulnerabilities show *Not checked* when the OSV lookup is off; coverage shows *Unavailable* without a committed report. The performance specialist reports structural signals only (no profiling data).

Endpoints: `GET /api/v1/investigations/types`; `POST` and `GET /api/v1/repositories/{id}/snapshots/{id}/investigations` (202 and history); `GET /api/v1/investigations/{id}`; `POST /api/v1/investigations/{id}/cancel`; `GET /api/v1/investigations/{id}/steps` (paged, filterable); `GET /api/v1/investigations/{id}/audit?format=json|csv`.

## Try it: example inputs for spring-petclinic

A quick way to exercise search, Q&A and impact analysis after analysing `https://github.com/spring-projects/spring-petclinic` (or the *Try spring-projects/spring-petclinic* link on the Add Repository page). Q&A and the AI summary need AI enabled (see [AI insights](#ai-insights-optional)); search and impact analysis do not.

**Code search** (`/repositories/:id/search`). Click **Index this snapshot** and wait for the index state to finish, then try the **Text** tab:

- `owner pets`
- `last name` (also matches identifiers such as `findByLastName`)
- `BindingResult`
- `cache`
- `vet specialties`
- Filters: Language `Java`, then file type `test`.

On the **Symbol** tab (needs an exact identifier, and works right after the analysis, without indexing):

- `OwnerController`
- `Owner.getPets`
- `org.springframework.samples.petclinic.owner.OwnerRepository`
- `PetTypeFormatter`
- `VetRepository`

**Ask (Q&A)** (`/repositories/:id/qa`, needs an indexed snapshot). Questions the code can answer:

- "How does the application look up owners by last name?"
- "Which controller handles adding a pet, and what validation applies?"
- "Where is caching configured and what is cached?"
- "How are vet specialties stored in the database?"

Two negative tests, which should answer that the evidence is insufficient rather than invent something:

- "Does this application have user authentication?"
- "How does the app send email notifications?"

Check that every citation points to a real file.

**Impact analysis** (`/repositories/:id/impact`). Pick `OwnerRepository`, `Owner` or `PetTypeRepository` as the symbol, then try these change descriptions:

- "Rename Owner.lastName to surname"
- "Make telephone optional on Owner"
- "Change the owner search to be case-insensitive"

Run it without AI first, look at the affected components, endpoints, tests and risk factors, then press **Analyze and summarize with AI** and compare.

## Authentication (MVP 8)

Off by default. `AUTH_ENABLED=false` keeps the application open (local use only; Docker Compose binds every port to `127.0.0.1`). **Never expose an instance with `AUTH_ENABLED=false`.** For a shared or public deployment set `AUTH_ENABLED=true`: the **backend** then answers `401` to every `/api/**` call without a valid session (the login page is only the interface for that rule). Open paths: `/actuator/health`, `GET /api/v1/auth/session`, `POST /api/v1/auth/login`, `POST /api/v1/auth/logout`.

| Variable | Meaning |
|---|---|
| `AUTH_ENABLED` | `false` (default) or `true`. With `true` the application **refuses to start** unless the two values below are valid |
| `AUTH_USERNAME` | The administrator account name (created at startup) |
| `AUTH_PASSWORD_HASH` | BCrypt hash (`$2a$`, `$2b$` or `$2y$`, cost 12 recommended) of the password. Never the password itself, and never commit a real one |
| `AUTH_SESSION_IDLE_TIMEOUT` / `AUTH_SESSION_ABSOLUTE_TIMEOUT` | Optional, defaults `PT2H` and `PT12H` |

Create the hash (pick one; the password is not echoed and not stored):

```sh
# Apache htpasswd (Linux/macOS, or Git Bash if it ships htpasswd)
htpasswd -nbBC 12 "" 'a-long-password' | cut -d: -f2 | tr -d '\n'

# No extra tools: Java 25 and the project's own dependencies (from backend/)
./mvnw -q dependency:build-classpath -Dmdep.outputFile=target/cp.txt -DincludeScope=runtime
java -cp "$(cat target/cp.txt)" tools/HashPassword.java          # Git Bash / Linux / macOS
java -cp (Get-Content target/cp.txt) tools/HashPassword.java     # PowerShell
```

Where to put it:

- **Docker Compose / `.env`:** every `$` in the hash must be written `$$`, for example `AUTH_PASSWORD_HASH=$$2a$$12$$abc...`. Compose would otherwise try to substitute `$2a`, `$12` and so on.
- **Railway's variable editor, a shell `export` (single quotes) or an IDE run configuration:** paste the hash exactly as printed.

Run the full stack locally with the login on:

```sh
# .env
AUTH_ENABLED=true
AUTH_USERNAME=operator
AUTH_PASSWORD_HASH=$$2a$$12$$...   # note the doubled dollars
docker compose up --build -d       # then open http://localhost:5173 and sign in

# without Docker (backend/, bash): note the single quotes around the hash
AUTH_ENABLED=true AUTH_USERNAME=operator AUTH_PASSWORD_HASH='$2a$12$...' ./mvnw spring-boot:test-run
# and in frontend/: npx -y pnpm@12.21.0 dev  (the Vite dev server proxies /api to :8080)
```

### Accounts and sign-up

With the login on, the account from `AUTH_USERNAME` / `AUTH_PASSWORD_HASH` is the **administrator**. Other people create **their own accounts** at `/signup` (a link on the login page), so you never share your password:

1. Set `REGISTRATION_INVITE_CODE` (a long random string) on the backend. **Blank means sign-up is closed.**
2. Send each person the app's address and the invite code, on a private channel.
3. They open the app, choose **Create an account**, pick a username (3 to 32 letters, digits, `.`, `_`, `-`) and a password (at least 10 characters), and enter the code. They are signed in straight away and can sign in again later with those credentials.

- **Separate data per user.** Each user sees, searches, asks about, exports and removes only the repositories they analyzed. Another user's repository id answers `404`, like an id that does not exist. Two users analyzing the same GitHub repository get two independent copies. Repositories analyzed before sign-up existed are assigned to the administrator at startup.
- **Per-user limits** protect your shared GitHub token and AI quota: `AUTH_MAX_ACTIVE_RUNS_PER_USER` (default 2 analyses at a time) and `AUTH_MAX_RUNS_PER_USER_PER_DAY` (default 30). The global queue limit still applies.
- **Abuse control.** Five wrong invite codes from one address lock sign-up for that address (`429` with `Retry-After`). Rotating `REGISTRATION_INVITE_CODE` stops further sign-ups; existing accounts keep working.
- **Passwords** are stored only as BCrypt hashes. There is no password reset by email: the administrator changes `AUTH_PASSWORD_HASH` for their own account; for other users, delete the row in `app_user` and let them sign up again (their data is removed with it).
- With `AUTH_ENABLED=false` there are no accounts and everything is shared, as before.

How it behaves:

- **Session:** server-side, in memory; cookie `REPOINTEL_SESSION` (`HttpOnly`, `SameSite=Lax`, `Secure` in the `prod` profile). Ends after 2 hours without a request, or 12 hours after login regardless. A new session id is issued at every login; logout invalidates it on the server. A backend restart ends all sessions.
- **CSRF:** the `XSRF-TOKEN` cookie must be copied into an `X-XSRF-TOKEN` header on every `POST`, `PUT`, `PATCH` and `DELETE` (the web app does this). Without it the call is `403`, even when signed in.
- **Throttling:** 5 failed logins per client address and per username within 15 minutes lock that key for 15 minutes (`429` with `Retry-After`; even the right password is refused meanwhile). A success clears the counters. Every credential failure returns the same message, "Invalid username or password".
- **Production profile (`SPRING_PROFILES_ACTIVE=prod`):** Swagger UI and `/v3/api-docs` are off, only `/actuator/health` is exposed, forwarded headers are honoured behind a proxy, and the session cookie is always `Secure`.
- **Rotating the password:** generate a new hash, change `AUTH_PASSWORD_HASH`, redeploy. All sessions end.
- **Deployment:** [docs/deployment-plan.md](docs/deployment-plan.md) (Railway backend, Vercel frontend with a plain `/api` rewrite).

## Sharing the hosted app

To let other people use your Railway/Vercel deployment with their own credentials (never share your own password):

1. **One-time setup (Railway, backend service):** add `REGISTRATION_INVITE_CODE`, a long random string (for example `openssl rand -base64 18`), and redeploy. Keep `AUTH_ENABLED=true`. Without the code, sign-up stays closed. Do not commit the code anywhere.
2. **Send the person** the Vercel URL and the invite code, on a private channel.
3. **They sign up:** open the URL, choose **Create an account** under the Sign in button (or go to `/signup`), pick a username and a password of at least 10 characters, and enter the invite code. They are signed in straight away and sign in the same way later.
4. **What they get:** their own empty workspace. Each user sees only the repositories they analyzed, and the per-user limits (2 analyses at a time, 30 a day by default) protect your GitHub token and Gemini quota.

Managing access:

| Situation | What to do |
|---|---|
| The invite code leaked or you want to stop new sign-ups | Change `REGISTRATION_INVITE_CODE` (or blank it to close sign-up) and redeploy. Existing accounts keep working |
| Someone forgot their password | There is no reset. Delete their row in `app_user` (Railway, Postgres service, Data tab or `psql`) and they sign up again; their repositories are removed with it |
| Remove someone's access | Delete their row in `app_user`; their data goes with it |
| Change your own (administrator) password | Generate a new hash, change `AUTH_PASSWORD_HASH`, redeploy |

Details of the accounts, limits and abuse controls are in [Accounts and sign-up](#accounts-and-sign-up).

## Email a SARIF report (optional)

**Email SARIF** on a findings list sends the same SARIF 2.1.0 file as **Export SARIF** (same filters) as an attachment, with a short plain-text summary and an optional note. The mail leaves from the Gmail account behind the MCP server: the backend calls that server's `gmail_send_email` tool over its SSE transport (`GET /sse`, authenticated with the `x-api-key` header). The button appears only when `GET /api/v1/features` reports the feature on; it is off by default.

- **Setup:** `SARIF_EMAIL_ENABLED=true`, `SARIF_EMAIL_MCP_URL` (the server's SSE address, for example `https://<service>.up.railway.app/sse`) and `SARIF_EMAIL_API_KEY` (the server's `API_KEY`; a Railway variable only, never logged). The MCP server must first be updated to accept attachments: [docs/mcp-email-attachment-contract.md](docs/mcp-email-attachment-contract.md). Until then the backend refuses to send (it checks the tool's schema) rather than sending a mail with no file.
- **Who can receive it:** the mail is sent from your own Gmail, so recipients are restricted. An address is accepted when the part **before the `@`** contains one of `SARIF_EMAIL_ALLOWED_NAME_WORDS` (default `brahma,saksham,akansha`, case-insensitive), or when the whole address is listed in `SARIF_EMAIL_ALLOWED_ADDRESSES`. The domain never grants access. One unapproved address refuses the whole send. Prefer exact addresses once the recipients are known (set the words to a blank list).
- **Limits:** at most `SARIF_EMAIL_MAX_RECIPIENTS` (3) recipients, a file of at most 8 MB (narrow the filters otherwise), and `SARIF_EMAIL_MAX_SENDS_PER_HOUR` (20) sends per hour for the whole instance (429 with `Retry-After`). The endpoint needs a signed-in session like every other `/api` call.
- **Errors:** 503 not set up, 400 invalid or unapproved recipient or oversized file, 429 over the hourly limit, 502 the MCP server failed or was unreachable (the UI says to try again or download instead). `SARIF_EMAIL_TIMEOUT` (default `PT30S`) bounds one send; keep it below Vercel's rewrite time limit.
- **What is in the file:** exactly what the download holds (titles, locations, rule ids, CWE/OWASP tags, no evidence excerpts or secret values). It does contain repository file paths, so mail it only to people who may see them.

## Deploying to Railway and Vercel

The full procedure, with every variable and check, is [docs/deployment-plan.md](docs/deployment-plan.md). In short:

- **Never deploy with `AUTH_ENABLED=false`.** An open instance on a public URL lets anyone spend your GitHub token, your Gemini quota and your Railway bill, and read every report.
- **Railway (backend and database):** a PostgreSQL service, a `backend` service with Root Directory `/backend` and config-as-code path `/backend/railway.toml`, one replica, and a volume at `/workspace`. Variables: `SPRING_PROFILES_ACTIVE=prod`, `PORT=8080`, `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` (from the Postgres service), `GITHUB_TOKEN`, `AUTH_ENABLED=true`, `AUTH_USERNAME`, `AUTH_PASSWORD_HASH`, and for Gemini `AI_ENABLED`, `AI_PROVIDERS_GEMINI_ENABLED`, `GEMINI_API_KEY`, `GEMINI_CHAT_MODEL`, `AI_PROVIDERS_GEMINI_DATA_HANDLING_ACKNOWLEDGED=true`. The default AI provider is Gemini. The Postgres service and the backend must be in the **same Railway project and environment**, otherwise the `${{Postgres...}}` references do not resolve and the backend falls back to `localhost`.
- **Small plans (Railway trial: 1 GB RAM, 500 MB volume):** set `JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=50` (leaves room for Semgrep), `REPOSITORY_INGESTION_MAX_EXTRACTED_SIZE_MB=250` and `REPOSITORY_SUBMISSION_MAX_PENDING_JOBS=2`. Optional: `AUTH_THROTTLE_WINDOW=PT10S` shortens the login lockout (default `PT15M`, 5 failures); a short window weakens the brute-force protection, so keep the password long and random.
- **Workspace volume:** platform volumes are mounted root-owned. [`backend/docker-entrypoint.sh`](backend/docker-entrypoint.sh) starts as root only to `chown` `/workspace`, then runs the JVM as the non-root `app` user. `RAILWAY_RUN_UID=0` is not needed and should not be set.
- **Vercel (frontend):** Root Directory `frontend`. [`frontend/vercel.json`](frontend/vercel.json) sends the same security headers as nginx and rewrites `/api/**` to Railway. **Set the rewrite's destination host to your backend's Railway domain** (it is not a secret) before deploying. `frontend/src/test/vercelConfig.test.ts` checks that the headers still match `nginx.conf`.
- **Check from outside:** `/actuator/health` returns 200, `/api/v1/repositories` returns 401 without a session; Swagger and OpenAPI are not reachable (401 without a session, not served at all in `prod`); through the Vercel URL, sign in, reload, sign out and run one analysis. For `POST` checks (login) send the `X-XSRF-TOKEN` header first, or the answer is 403.
- **Verified on a real deployment (Railway trial plan and Vercel Hobby):** sign-in and the `HttpOnly` / `Secure` session cookie through the Vercel rewrite, login throttling (`429` with `Retry-After`), a spring-petclinic analysis end to end, and a clean browser console (no CSP violations). **Not verified yet:** the Docker Compose stack after the entrypoint change, `Retry-After` as seen through Vercel's rewrite, and Vercel's time limit for rewritten requests (keep `AI_TIMEOUT_SECONDS` below it). These are listed as checks in the deployment plan.

## Configuration reference

All keys live in `backend/src/main/resources/application.yml` and can be overridden with environment variables or `-D` properties.

| Area | Keys |
|---|---|
| Limits | `repository.ingestion.max-repository-size-mb`, `max-tarball-size-mb`, `max-extracted-size-mb`, `max-file-size-kb`, `max-file-count`, `excluded-directories` |
| Workspace | `repository.workspace.root` (`WORKSPACE_ROOT`), `retain-after-analysis`, `sweep-interval` |
| Jobs and rate limits | `analysis.jobs.max-concurrent-jobs`, `queue-capacity`, `max-analysis-duration`; `repository.submission.max-pending-jobs`, `rate-limit.capacity`, `rate-limit.refill-period` |
| Results | `analysis.results.max-excerpt-length`, `max-findings-per-analyzer` |
| GitHub | `github.token`, `api-base-url`, `allowed-hosts`, timeouts, `retry.*` |
| Analyzer toggles | `analysis.analyzers.<analyzer-id>.enabled` and `.options.*` (for example `java-code-analyzer` option `include-tests`) |
| Architecture | `analysis.analyzers.spring-architecture-analyzer.options.include-tests` (default false), `max-symbols` (50000), `max-edges` (200000), `max-file-kb` (512); layer, repository and package rules in `backend/src/main/resources/architecture/spring-architecture.yml` |
| Vulnerability lookup | `analysis.vulnerabilities.osv.*` |
| Login (MVP 8) | `auth.enabled` (`AUTH_ENABLED`), `auth.username` (`AUTH_USERNAME`), `auth.password-hash` (`AUTH_PASSWORD_HASH`), `auth.session.{idle-timeout, absolute-timeout}`, `auth.throttle.{max-failures, window, max-tracked-keys}`; session cookie settings `server.servlet.session.cookie.*` |
| AI (optional) | `ai.enabled` (`AI_ENABLED`), `default-provider`, `fallback-providers`, `features.<feature>.{provider,model}`, `providers.<id>.{enabled, base-url, api-key, chat-model, data-handling-acknowledged, allowed-hosts, max-context-tokens, structured-output, input-price-per-million-tokens, output-price-per-million-tokens, currency}`, `limits.*`, `cache.{enabled,ttl}`, `token-estimate.chars-per-token`, `source.{allow-download,max-lines}`, `health-cache-ttl`, `rate-limit-cooldown`, `allow-hosted-for-private-repositories`, `setup-guide-url`; prompt templates in `backend/src/main/resources/ai/prompt/` |
| Embeddings (optional) | `ai.providers.<id>.embedding-model` (`OLLAMA_EMBEDDING_MODEL`, `GEMINI_EMBEDDING_MODEL`), `ai.embedding.{provider (AI_EMBEDDING_PROVIDER), batch-size, max-input-chars, max-batches-per-index, batch-interval (AI_EMBEDDING_BATCH_INTERVAL), rate-limit-retries (AI_EMBEDDING_RATE_LIMIT_RETRIES), rate-limit-wait (AI_EMBEDDING_RATE_LIMIT_WAIT)}` |
| Agentic investigations | `agent.types.{top-risks,full-review}.{max-ai-calls (AGENT_TOP_RISKS_MAX_AI_CALLS, AGENT_FULL_REVIEW_MAX_AI_CALLS), max-tokens (AGENT_*_MAX_TOKENS), max-tool-invocations, max-duration}`, `agent.{max-concurrent-runs, queue-capacity, max-findings-per-category, max-priority-items, impact-targets, source-excerpts, excerpt-lines}`; prompts `investigate-specialist.v1.yml`, `investigate-synthesis.v1.yml` |
| Email SARIF (optional) | `sarif-email.{enabled (SARIF_EMAIL_ENABLED), mcp-url (SARIF_EMAIL_MCP_URL), api-key (SARIF_EMAIL_API_KEY), allowed-name-words (SARIF_EMAIL_ALLOWED_NAME_WORDS), allowed-addresses (SARIF_EMAIL_ALLOWED_ADDRESSES), max-recipients, max-attachment-bytes, timeout, max-sends-per-hour, require-https}` |
| Impact analysis | `impact.{default-depth (IMPACT_DEFAULT_DEPTH), max-depth (IMPACT_MAX_DEPTH), max-components, max-graph-rows, max-picker-results, suggestion-candidates, diagram-nodes}` |
| Search index and Q&A | `rag.indexing.{allow-download, max-file-kb, max-files, max-chunks, max-chunk-lines, window-lines, window-overlap, excluded-files, queue-capacity}`, `rag.retrieval.{top-k, candidates, rrf-k, vector-store (RAG_VECTOR_STORE), max-in-process-vectors, max-search-results}`, `rag.qa.{max-question-chars, history-turns, history-answer-chars, max-questions-per-snapshot (RAG_MAX_QUESTIONS_PER_SNAPSHOT)}` |

## Known limitations

- Impact analysis (MVP 5): Java and Spring only, static and without a classpath. Calls on library types, chained expressions, lambdas and static imports have no resolved target; reflection, runtime wiring, generated code, callers outside the repository and framework-invoked code are not seen. Dynamic dispatch is approximated by method name and parameter count in the project's own supertypes and is always labelled Possible. Tests are linked by the names in their source; tests that reach code only through HTTP (MockMvc) are not linked. The graph traversals are relational PostgreSQL queries; measured latencies are in the MVP 5 completion report.
- Investigations (MVP 6): the specialists read stored analysis results only; AI steps see analyzer evidence and, in the synthesis, a few source excerpts, never a whole repository. The performance specialist has no runtime data. The audit hash chain is tamper evidence for database edits, not a signature. A restart fails running investigations. UI (MVP 7): the design's Compare, follow-up chips, thumbs up/down, Save Policy and similar elements were intentionally dropped because the backend has nothing behind them (see the MVP 7 completion report for the full list). Search and analyzer filters on findings are applied by the server; the symbol picker is a search box with a result list rather than a combobox with arrow-key navigation.
- Only **direct** dependencies are inventoried; transitive dependencies are not resolved.
- Versions supplied by **remote parents or BOMs** (for example `spring-boot-starter-parent`) are not resolved and are labelled as such.
- Tests are **never executed**. Coverage appears only when a JaCoCo report is committed in the repository and may be stale; otherwise it says "unavailable", never 0%.
- "Outdated dependency" detection is not implemented.
- Deep analysis exists for Java/Maven; other stacks get generic analysis (structure, secrets, test files, npm dependencies) and an honest "unsupported" matrix, including for architecture.
- Architecture discovery reads source only, with **no classpath**: types and inherited methods from libraries are not resolved (kept by name, labelled *unresolved*); calls are resolved only when the receiver's declared type is visible; reflection, proxies, conditional beans, `@Bean` methods, XML configuration, interface-declared or functional endpoints and Gradle modules are not analysed; test sources are excluded by default. Layers from package names alone and all pattern candidates except Spring Data repositories are *Likely* or *Possible*, never *Detected*.
- AI insights (optional) are explanations, not analysis results: they can be wrong, are marked AI-generated and list their evidence. They see at most a bounded excerpt plus parser facts (no classpath, no runtime behaviour); class source excerpts start at the declaration, so Javadoc above a class is not included. The per-analysis call budget is counted per analysis run, and an in-progress budget reservation is held in memory (one backend instance). Insights for non-Java repositories are limited to findings, modules and technical debt (no symbols).
- Search and Q&A (MVP 4): indexing is a separate step per snapshot (not part of the analysis). Text search does not stem words (*policies* does not match *policy*). Symbol search covers the Java symbol graph only; other languages fall back to type and method names of indexed chunks where there are any (none for line windows). Semantic search was verified with a deterministic stand-in embedder in tests, not with a real embedding model (see the MVP 4 completion report). The Q&A budget in progress is held in memory (one backend instance), like the insight budget.
- **Email SARIF** sends from one shared Gmail account to a small approved list; there is no per-user sender, no delivery tracking beyond the Gmail message id, and the hourly limit is per process. The approval rule on the name part of an address is a convenience guard, not identity verification: anyone can register an address containing an approved word, so use exact addresses (`SARIF_EMAIL_ALLOWED_ADDRESSES`) when it matters.
- **Login (MVP 8)** is an administrator plus invite-code sign-ups: no password reset by email (change `AUTH_PASSWORD_HASH` for the administrator), no roles beyond that, no second factor, no per-user AI settings. Sessions are held in memory, so a backend restart signs everyone out, and the login throttle is per process (one replica). With `AUTH_ENABLED=false` there is no authentication at all: never expose such an instance to a network.

## Run without Docker

### Running the backend

All commands run from `backend/`.

#### Option A: zero-install (embedded PostgreSQL)

```sh
./mvnw spring-boot:test-run
```

Starts the app on a real PostgreSQL started from embedded binaries. No database install is needed. Data is discarded when the process stops.

#### Option B: native PostgreSQL (persistent)

1. Install PostgreSQL 16+ (Windows: the EDB installer). Or skip steps 1–2 and run `docker compose up -d postgres`, which creates the same role and database.
2. Create the role and database once (idempotent):

   ```sh
   psql -U postgres -f scripts/db/create-dev-db.sql
   # or with your own password:
   psql -U postgres -v db_password=yourpassword -f scripts/db/create-dev-db.sql
   ```

   Run this from the repository root.
3. Start the app:

   ```sh
   ./mvnw spring-boot:run
   ```

   It connects with the defaults `jdbc:postgresql://localhost:5432/repointelligence`, user `repointel`, password `repointel_dev`. Override them with `DB_URL`, `DB_USERNAME` and `DB_PASSWORD`. See [.env.example](.env.example) for all variables.

Flyway applies the migrations in `backend/src/main/resources/db/migration/` on startup in both options.

Check it is running: `http://localhost:8080/actuator/health` should return `{"status":"UP"}`.

### Running the frontend

Requires Node.js 22+ and pnpm (`npm i -g pnpm`). All commands run from `frontend/`.

```sh
pnpm install
pnpm dev        # http://localhost:5173, proxies /api to http://localhost:8080
```

Start the backend first (see above) so the `/api` proxy has something to reach.

Repository-derived text (file paths, code excerpts, findings) is untrusted: it must never be rendered as HTML. Do not use `dangerouslySetInnerHTML`; ESLint fails the build if it appears.

## Running tests

```sh
# backend (from backend/)
./mvnw clean verify

# frontend (from frontend/)
pnpm lint && pnpm typecheck && pnpm test --run && pnpm build

# backend with the login switched on for every MockMvc request (MVP 8; a signed-in test user and CSRF token are
# added to each request, so the whole existing suite runs behind the real filter chain)
./mvnw clean verify -Dspring.profiles.active=authon
```

Backend database tests use embedded PostgreSQL (no H2, no Docker). The embedded binaries have no pgvector, so those tests use the in-process vector store; `PgVectorStoreTests` checks the pgvector store against a real database when `PGVECTOR_TEST_DB_URL` points to an empty test database with the extension (for example `CREATE DATABASE repointel_vector_test` in the Docker Compose database, then `PGVECTOR_TEST_DB_URL=jdbc:postgresql://localhost:5432/repointel_vector_test ./mvnw test -Dtest=PgVectorStoreTests`; it cleans that database).

The retrieval evaluation (`RetrievalEvaluationTests`, questions in `backend/src/test/resources/rag-eval/questions.yml`) writes recall@5 and MRR per retrieval mode to `backend/target/rag-eval/report.md` and fails when a mode drops below its threshold.

`./mvnw verify` also runs a Spotless check (unused imports, trailing whitespace, final newline). Fix violations with `./mvnw spotless:apply`.

Architecture evaluation fixtures live in `backend/src/test/resources/fixtures/spring-boot-architecture` and `spring-multi-module`, each with an `EXPECTED.md` that the tests assert. The Mermaid diagrams generated for them are golden files in `backend/src/test/resources/golden/`: `ArchitectureE2eTests` fails when the output changes, and the frontend test `src/lib/mermaid.test.ts` parses every golden file with the real Mermaid parser. After an intended change, regenerate them with `./mvnw test -Dtest=ArchitectureE2eTests -Dgolden.update=true` and review the diff.

## Continuous integration

[.github/workflows/ci.yml](.github/workflows/ci.yml) runs on pushes to `main` and on pull requests:

- **Backend:** JDK 25, `./mvnw -B clean verify` (tests on embedded PostgreSQL, no Docker, plus the Spotless check). Test reports are uploaded as an artifact.
- **Frontend:** Node 22, `pnpm install --frozen-lockfile`, `pnpm lint`, `pnpm typecheck`, `pnpm test --run`, `pnpm build`.
- **Docker images:** `docker compose config` and `docker compose build`, so the Docker run keeps working. No tests run in containers.

Tests that need external CLIs (for example Semgrep) are tagged and excluded by default; the Semgrep parser, unavailability and process-kill behaviour are covered without the CLI.

## Troubleshooting

- **`docker compose` cannot connect to the Docker API:** start Docker Desktop and wait until it reports that the engine is running.
- **Docker: "port is already allocated":** a native PostgreSQL, an earlier `mvnw spring-boot:run` or `pnpm dev` is using 5432, 8080 or 5173. Stop it or change `POSTGRES_PORT`/`BACKEND_PORT`/`FRONTEND_PORT` in `.env`.
- **Docker: backend fails with "password authentication failed":** `DB_USERNAME`/`DB_PASSWORD` changed after the database volume was created. Restore the old values or run `docker compose down -v` (deletes the data).
- **Docker: code changes do not show up:** rebuild with `docker compose up --build`.
- **Maven fails with "release version 25 not supported":** `JAVA_HOME` points to an older JDK. Set it to JDK 25 and open a new terminal.
- **Port 8080 or 5173 already in use:** stop the previous run of the backend or `pnpm dev`.
- **Frontend tests crash on startup with an undici error:** your Node is older than a dependency requires; jsdom is pinned to a release that supports Node 22.12+.
- **Backend cannot connect to PostgreSQL:** use `./mvnw spring-boot:test-run` (embedded database), or run `scripts/db/create-dev-db.sql` against your native PostgreSQL and check `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`.
- **`mvnw: Permission denied` on Linux/macOS:** run `chmod +x mvnw`.

## Selected versions

| Component | Version |
|---|---|
| Java | 25 |
| Spring Boot | 4.1.2 |
| Spring Security (login, MVP 8) | 7.1.2, managed by the Spring Boot BOM (`spring-boot-starter-security`) |
| PMD (in-process) | 7.29.0 |
| JavaParser | 3.28.2 |
| maven-model (POM reading only) | 3.9.16 |
| springdoc-openapi | 3.2.0 |
| PostgreSQL (embedded, tests) | 16.16 |
| PostgreSQL (Docker Compose) | `postgres:16-alpine` + pgvector 0.8.7 (`db/Dockerfile`, built from the checksum-pinned source release) |
| Semgrep (Docker backend image) | 1.186.0 |
| zonky embedded-postgres | 2.2.2 |
| Node.js (tested) | 22.14 |
| pnpm | 12 |
| React / React DOM | 19.3 |
| React Router | 8.5 |
| Vite | 8.3 |
| TypeScript | 5.9 |
| Tailwind CSS | 4.3 |
| TanStack Query | 5.108 |
| Mermaid | 11.17.2 (pinned) |
| react-markdown (AI text, no raw HTML) | 10.1.0 (pinned) |
| networknt json-schema-validator (AI output) | 3.0.8 |
| Vitest / jsdom / MSW | 5.1 / 29.1 / 3.0 |
| Geist Variable / JetBrains Mono Variable (`@fontsource-variable/*`, self-hosted, SIL OFL 1.1) | 5.3.0 / 5.3.0 |
| vitest-axe / axe-core (accessibility tests) | 0.1.0 / 4.14.1 |
| @playwright/test (optional browser check, `pnpm e2e`) | 1.65.1 |

jsdom is pinned to 29.x because jsdom 31 requires Node 22.22+.

## Implementing the next MVP with Claude Code

The project includes a Claude Code agent, [`.claude/agents/mvp-executor.md`](.claude/agents/mvp-executor.md), that implements one MVP of [docs/implementationPlan.md](docs/implementationPlan.md) end to end. It:

- creates a branch `mvp<N>` and commits each step on it;
- runs the full backend and frontend checks after every step and fixes problems at the cause;
- verifies the result in the Docker stack with one real analysis;
- writes `docs/mvp<N>-completion-report.md` and updates the README, plan and overview;
- returns a developer-oriented report (design walkthrough, issues and fixes, decisions, considerations, recommendations).

It never pushes or merges. In Claude Code, opened in this repository, ask for example:

```text
Use the mvp-executor agent to execute MVP 3
```

Then review the branch and merge it yourself (`git merge --ff-only mvp<N>` on `main`, then `git push`). The agent works without Docker if the daemon is not running, and without `GITHUB_TOKEN` (it keeps live GitHub calls to one analysis).
