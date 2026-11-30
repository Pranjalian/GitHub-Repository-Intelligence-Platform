-- MVP 6 (agentic investigations): one investigation of one snapshot, and its step-by-step audit trail.
-- A run only ever reads the results of the latest completed analysis run of its snapshot; it never writes to
-- any other table. Every step is stored with its inputs, output, evidence references and a hash that chains it
-- to the previous step (tamper evidence, not a signature), so the trail can be re-verified when it is read.
CREATE TABLE agent_run (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    repository_id       uuid         NOT NULL REFERENCES repository (id) ON DELETE CASCADE,
    snapshot_id         uuid         NOT NULL REFERENCES repository_snapshot (id) ON DELETE CASCADE,
    -- the completed analysis run whose stored results are investigated
    analysis_run_id     uuid         NOT NULL REFERENCES analysis_run (id) ON DELETE CASCADE,
    -- TOP_RISKS / FULL_REVIEW
    type                varchar(32)  NOT NULL,
    -- QUEUED / RUNNING / COMPLETED / BUDGET_REACHED / FAILED / CANCELLED
    status              varchar(24)  NOT NULL,
    requested_at        timestamptz  NOT NULL,
    started_at          timestamptz,
    completed_at        timestamptz,
    provider_preference varchar(50),
    hosted_permitted    boolean      NOT NULL,
    -- the budgets in force when the run was requested (a copy of the configuration at that time)
    max_ai_calls        integer      NOT NULL,
    max_tokens          integer      NOT NULL,
    max_tool_invocations integer     NOT NULL,
    max_duration_ms     bigint       NOT NULL,
    -- what the run used
    ai_calls            integer      NOT NULL DEFAULT 0,
    tokens_used         integer      NOT NULL DEFAULT 0,
    -- true when at least one of the counted tokens is a local estimate, not a provider-reported number
    tokens_estimated    boolean      NOT NULL DEFAULT false,
    tool_invocations    integer      NOT NULL DEFAULT 0,
    -- only when pricing is configured for the provider; never invented
    estimated_cost      numeric(14, 6),
    currency            varchar(8),
    specialist_count    integer      NOT NULL DEFAULT 0,
    step_count          integer      NOT NULL DEFAULT 0,
    -- true when a budget or a cancellation stopped part of the work: the report is then partial
    partial             boolean      NOT NULL DEFAULT false,
    budget_reason       text,
    failure_reason      text,
    cancel_requested    boolean      NOT NULL DEFAULT false,
    -- the consolidated report as JSON (secret-redacted), set when the run ends
    report_json         text,
    -- SHA-256 over the run's identity, counters and the hash of its last step; set when the run ends
    ledger_hash         varchar(64)
);
CREATE INDEX idx_agent_run_scope ON agent_run (repository_id, snapshot_id, requested_at DESC);
CREATE INDEX idx_agent_run_status ON agent_run (status);

CREATE TABLE agent_step (
    id               uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id           uuid         NOT NULL REFERENCES agent_run (id) ON DELETE CASCADE,
    ordinal          integer      NOT NULL,
    -- the specialist role the step belongs to (REPOSITORY, ARCHITECTURE, ..., or ORCHESTRATOR)
    role             varchar(24)  NOT NULL,
    tool_id          varchar(64)  NOT NULL,
    -- DETERMINISTIC (a backend tool or rule) / AI (one gateway call)
    engine           varchar(16)  NOT NULL,
    -- SUCCESS / WARN / FAILED / SKIPPED / REJECTED
    status           varchar(16)  NOT NULL,
    -- true only for a step that changed something; always false while every tool is read-only
    write_action     boolean      NOT NULL DEFAULT false,
    started_at       timestamptz  NOT NULL,
    duration_ms      bigint       NOT NULL,
    -- JSON texts (secret-redacted), stored as text so that the hashed bytes are exactly the stored bytes
    inputs_json      text         NOT NULL,
    output_json      text         NOT NULL,
    output_text      text,
    evidence_json    text         NOT NULL,
    warnings_json    text         NOT NULL,
    ai_json          text,
    input_tokens     integer,
    output_tokens    integer,
    tokens_estimated boolean      NOT NULL DEFAULT false,
    prev_hash        varchar(64)  NOT NULL,
    record_hash      varchar(64)  NOT NULL,
    CONSTRAINT uq_agent_step_ordinal UNIQUE (run_id, ordinal)
);
