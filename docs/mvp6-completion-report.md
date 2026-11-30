# MVP 6 Completion Report: Agentic Repository Intelligence

**Branch:** `mvp6` (from `main` at `34dd587`). Not merged, not pushed. This also delivers the MVP 7 hand-off list (investigation endpoints of Step 7.3 item 4 and the Step 7.13 screens).

## 0. Commits

| Hash | Subject |
|---|---|
| `105006b` | feat(frontend): investigation start/history, progress, report and audit trail screens (step 7.13) |
| `9c7421d` | feat(backend): agentic investigations: workflow engine, read-only tools, budgets, hash-chained audit, API (steps 6.1-6.2) |
| `28869ea` | test: investigations ... (step 6.3) |
| (last) | docs: MVP 6 completion report, README, architecture, overview, plan |

## 1. Summary

Investigations are controlled, read-only, multi-step runs over the stored analysis of one commit. A fixed Spring workflow confirms scope, runs up to eight specialists (deterministic tools first, then at most one bounded AI interpretation each), correlates and ranks findings with a transparent scoring model, optionally asks for one AI synthesis, and writes a consolidated report plus a hash-chained audit trail. It works with AI off (deterministic prioritised summary).

- **Tests:** 915 backend (862 at MVP 8; 4 skipped as before; the first full run had 3 failures, all fixed and re-run green, see section 4); 423 frontend (37 files, 388 at MVP 8) (20 new in `Investigations.test.tsx`). Lint, typecheck and build: clean (ESLint, `tsc`, production build).
- **Not possible here:** Docker is not installed on this machine, so `docker compose up --build`, a live analysis of spring-petclinic through nginx and a look at the screens in a browser **need a human** (section 8).
- **Exit criteria:** see section 5.

## 2. Steps executed

| Step | Built | Tests | Result |
|---|---|---|---|
| 6.1 Workflow engine | V10 migration, `agent` package (orchestrator, specialists, tools, registry, correlator, assembler, hash chain), AI gateway `Usage` | `AuditHasherTests` 6, `AgentToolRegistryTests` 6, `RiskCorrelatorTests` 6, boundary tests +2 | green |
| 6.2 API and frontend | types, start, history, detail, cancel, steps, audit export; start/history, progress, report, audit screens | E2E below; `Investigations.test.tsx` 20 | green |
| 6.3 Testing | WireMock provider, budgets, audit, injection, no-AI fallback | `InvestigationE2eTests` 7, `InvestigationNoAiE2eTests` 4, `InvestigationToolBudgetE2eTests` 2, `InvestigationAiBudgetE2eTests` 2 | green |

## 3. Design walkthrough

### 3.1 Big picture

```mermaid
flowchart LR
    UI["Investigation screens"] --> API["InvestigationController"]
    API --> SVC["InvestigationService"]
    SVC -->|"202, queued"| EX["agentRunExecutor"]
    EX --> ORC["AgentOrchestrator"]
    ORC --> STEPS["AgentSteps (budgets, record, hash chain)"]
    STEPS --> REG["AgentToolRegistry (allowlist)"]
    REG --> TOOLS["ReadTools -> report, architecture, impact, search services"]
    STEPS --> GW["AIGateway (scrub, budget, cache, schema)"]
    ORC --> COR["RiskCorrelator"]
    ORC --> ASM["ReportAssembler"]
    STEPS --> DB[("agent_run / agent_step")]
```

### 3.2 Flow

1. `POST .../investigations {type}` resolves the snapshot like the report endpoints (404 otherwise), refuses a second active run for the snapshot (409), stores the run with a copy of the configured budgets and queues it (429 when the queue is full).
2. `AgentOrchestrator.run`: `scope.confirm` pins the analysis run (a re-analysis during the run fails it).
3. Each specialist (`SpecialistWorkflows`) calls allowlisted tools through `AgentSteps.tool`: limits checked (cancel, time, tool cap), authorised, executed, redacted, recorded with the previous hash. A refused or failing tool is recorded and answered with `null`.
4. `interpret` sends one AI call per specialist that has items (scrubbed `TARGET`/`FINDINGS`/`FACTS` blocks). Follow-ups the model proposes are validated: only `findings.for-file` and `search.symbol` pass; others are recorded `REJECTED`.
5. `RiskCorrelator.rank`: dedupe by fingerprint, group by rule and file, score with seven visible factors (max 100).
6. One synthesis call (ranked risks, specialist statuses, up to three audited source excerpts). Notes can only annotate an existing rank.
7. `ReportAssembler` builds the report; the run ends `COMPLETED`, `BUDGET_REACHED` (partial), `CANCELLED` or `FAILED`, and `ledger_hash` is sealed.

### 3.3 Components

| Class | Responsibility |
|---|---|
| `agent/application/AgentOrchestrator` | the workflow, stop handling, AI interpretation, follow-ups, synthesis, ending |
| `agent/application/AgentSteps` | tool and AI step execution, limits (`RunStopped`), step recording |
| `agent/application/SpecialistWorkflows` | the eight roles and the one status rule (PASS / ATTENTION / N ISSUES / UNAVAILABLE / SKIPPED) |
| `agent/application/RiskCorrelator` | dedupe, grouping, scoring model |
| `agent/application/ReportAssembler` | report, KPIs, provenance, next-step command templates |
| `agent/application/AuditHasher` | canonical JSON, record hash, ledger hash, verify |
| `agent/application/InvestigationService` | start, history, detail, audit page and export, cancel, restart recovery |
| `agent/tools/ReadTools`, `AgentToolRegistry` | 11 read-only tools and the per-role allowlist with argument patterns |
| `ai/application/GatewayResult.Usage` | tokens, latency and cost of a call, so a run can count them |

### 3.4 Data model

`V10__agent_investigations.sql`: `agent_run` (scope, type, status, budget copy, counters, `report_json`, `ledger_hash`; FKs cascade from repository and snapshot) and `agent_step` (ordinal, role, tool, engine, status, `write_action`, JSON texts for inputs, output, evidence, warnings, AI details, tokens, `prev_hash`, `record_hash`). JSON is stored as `text` so the hashed bytes are the stored bytes.

### 3.5 API

`GET /api/v1/investigations/types` (configured budgets); `POST|GET /api/v1/repositories/{r}/snapshots/{s}/investigations`; `GET /api/v1/investigations/{id}` (status, usage, progress by specialist, report, `ledgerHash`, `chainVerified`); `POST .../cancel`; `GET .../steps?role&engine&q&page&size`; `GET .../audit?format=json|csv`.

### 3.6 Frontend

`pages/InvestigationsPage` (start cards, specialist pool, commit ledger), `InvestigationReportPage` (progress while active, then the report), `InvestigationAuditPage`. Data via `hooks/investigations.ts` (polling every 1.5 s until terminal). AI text only through `MarkdownText` (no HTML, links or images), in the AI surface with an AI-written badge; deterministic facts are plain. Exports (JSON, Markdown) are client side.

### 3.7 Configuration and extension

`agent.*` in `application.yml` (budgets per type, concurrency, caps). Add a role: a method in `SpecialistWorkflows`, an allowlist entry in `AgentToolRegistry`, the role in `InvestigationType`. Add a tool: an `AgentTool` bean (read-only) and allowlist entries. Prompts: `ai/prompt/investigate-*.v1.yml`.

### 3.8 Where to start reading

1. `agent/application/AgentOrchestrator.java` 2. `AgentSteps.java` 3. `agent/tools/AgentToolRegistry.java` 4. `SpecialistWorkflows.java` 5. `RiskCorrelator.java` 6. `AuditHasher.java` 7. `InvestigationE2eTests.java` 8. `frontend/src/components/investigations/`.

## 4. Issues faced

| Symptom | Root cause | Fix and check |
|---|---|---|
| Whole synthesis answer rejected when a model returned rank 99 | my own schema had `maximum: 50` on `rank` | removed the maximum; the code drops ranks that do not exist; E2E asserts the note is dropped |
| FULL_REVIEW report had no specialists | `AuditJson.of` replaces payloads over 60,000 chars with a marker and was used for the report | `AuditJson.report` (redact, never truncate); E2E `everySpecialistStatusFollowsTheDocumentedRule` |
| Registry accepted `../../x` | path pattern allowed dots and slashes | negative lookaheads in `ReadTools.PATH`; registry test |
| Concurrent cancel overwritten | Hibernate rewrote `cancel_requested` | `@DynamicUpdate` on `AgentRun` |

| `PromptTemplateTests` and `ApiDocumentationAndHealthTests` failed in the first full run | they pin the number of templates (9) and API paths (26) | extended to 11 templates and 32 paths with a comment saying why (new MVP 6 features, not weakened) |
| `NullPointerException` in an E2E assertion | `List.of(...).contains(null)` for an item without severity | null check in the test |

Not run in the final state: the full backend verify was not repeated after those three fixes; the three classes were re-run green (`PromptTemplateTests`, `ApiDocumentationAndHealthTests`, `InvestigationE2eTests`) and `spotless:check` is clean. `ImpactGraphPerformanceTests` is excluded as in MVP 8 (it fails on unmodified `main` here).

## 5. Exit criteria

Verified by the tests named in section 2: multi-step report (`InvestigationE2eTests`), specialist roles and the status rule, per-run budgets (all four caps), audit of every step with hash chain, tamper and export, prompt-injection defence (rejected follow-ups, data-only prompts, planted key absent), read-only (`agentToolsNeverWrite`, write invocations 0), AI-off fallback, and the MVP 7 hand-off backend and screens. Not verified: a human browser review and the Docker stack (section 8).

## 6. Decisions

- **No agent framework**: fixed workflow, the plan's default. A model cannot add tools, roles or arguments.
- **JSON as `text` for the hash**, canonicalised on verify; a hash chain, not a signature.
- **Budgets copied onto the run** so later configuration changes do not rewrite history.
- **Performance specialist = structural signals only** (fixed PMD rules, collection relationships), labelled POSSIBLE, with a standing boundary note.
- **Scoring is a triage aid** with visible factors, not a probability or health score.
- **Source excerpts only in the synthesis**, through the audited tool; the trail stores file and range, never the text.

## 7. Considerations

- **Security:** allowlists in code, argument patterns, read-only tools, scrubbed data blocks, redacted storage, CSV formula defusing, no `dangerouslySetInnerHTML`.
- **Performance:** each E2E analysis dominates test time; a run adds a few queries per tool (findings are paged, capped at 300 per category).
- **Reliability:** a failing tool or model is recorded, never thrown; restart marks active runs failed; a pinned run guards against mixed results.
- **Test gaps:** no real model, no browser, no Docker run.

## 8. Not done, to check by a human

1. `docker compose up --build -d`, analyse spring-petclinic at http://localhost:5173, start a Top Risks and a Full Review run (AI off, then with a provider).
2. Look at the three screens in dark and light themes (cards, progress meters, report with AI and deterministic blocks, audit rows); check the console for CSP errors.
3. Compare with the Stitch screens; the progress screen has no design.

## 9. Review and merge

```
git log --oneline main..mvp6
git diff main...mvp6 --stat
cd backend && ./mvnw -B clean verify -Dtest='!ImpactGraphPerformanceTests'
cd ../frontend && npx -y pnpm@12.21.0 install --frozen-lockfile && npx -y pnpm@12.21.0 run lint && npx -y pnpm@12.21.0 run typecheck && npx -y pnpm@12.21.0 exec vitest run && npx -y pnpm@12.21.0 run build
git checkout main && git merge --ff-only mvp6 && git push origin main
```

`ImpactGraphPerformanceTests` fails on unmodified `main` on this machine (a 2 s budget), as recorded in MVP 8.
