package com.repointelligence.agent.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One investigation of one snapshot. Counters are updated as the run goes, so progress can be polled. */
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "agent_run")
public class AgentRun {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(name = "repository_id", nullable = false, updatable = false)
	private UUID repositoryId;

	@Column(name = "snapshot_id", nullable = false, updatable = false)
	private UUID snapshotId;

	@Column(name = "analysis_run_id", nullable = false, updatable = false)
	private UUID analysisRunId;

	@Enumerated(EnumType.STRING)
	@Column(name = "type", nullable = false, updatable = false)
	private InvestigationType type;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false)
	private AgentRunStatus status;

	@Column(name = "requested_at", nullable = false, updatable = false)
	private Instant requestedAt;

	@Column(name = "started_at")
	private Instant startedAt;

	@Column(name = "completed_at")
	private Instant completedAt;

	@Column(name = "provider_preference", updatable = false)
	private String providerPreference;

	@Column(name = "hosted_permitted", nullable = false, updatable = false)
	private boolean hostedPermitted;

	@Column(name = "max_ai_calls", nullable = false, updatable = false)
	private int maxAiCalls;

	@Column(name = "max_tokens", nullable = false, updatable = false)
	private int maxTokens;

	@Column(name = "max_tool_invocations", nullable = false, updatable = false)
	private int maxToolInvocations;

	@Column(name = "max_duration_ms", nullable = false, updatable = false)
	private long maxDurationMs;

	@Column(name = "ai_calls", nullable = false)
	private int aiCalls;

	@Column(name = "tokens_used", nullable = false)
	private int tokensUsed;

	@Column(name = "tokens_estimated", nullable = false)
	private boolean tokensEstimated;

	@Column(name = "tool_invocations", nullable = false)
	private int toolInvocations;

	@Column(name = "estimated_cost")
	private BigDecimal estimatedCost;

	@Column(name = "currency")
	private String currency;

	@Column(name = "specialist_count", nullable = false)
	private int specialistCount;

	@Column(name = "step_count", nullable = false)
	private int stepCount;

	@Column(name = "partial", nullable = false)
	private boolean partial;

	@Column(name = "budget_reason")
	private String budgetReason;

	@Column(name = "failure_reason")
	private String failureReason;

	@Column(name = "cancel_requested", nullable = false)
	private boolean cancelRequested;

	@Column(name = "report_json")
	private String reportJson;

	@Column(name = "ledger_hash")
	private String ledgerHash;

	protected AgentRun() {
	}

	public AgentRun(UUID repositoryId, UUID snapshotId, UUID analysisRunId, InvestigationType type, Instant requestedAt,
			String providerPreference, boolean hostedPermitted, int maxAiCalls, int maxTokens, int maxToolInvocations,
			long maxDurationMs) {
		this.repositoryId = repositoryId;
		this.snapshotId = snapshotId;
		this.analysisRunId = analysisRunId;
		this.type = type;
		this.status = AgentRunStatus.QUEUED;
		this.requestedAt = requestedAt;
		this.providerPreference = providerPreference;
		this.hostedPermitted = hostedPermitted;
		this.maxAiCalls = maxAiCalls;
		this.maxTokens = maxTokens;
		this.maxToolInvocations = maxToolInvocations;
		this.maxDurationMs = maxDurationMs;
		this.specialistCount = type.roles().size();
	}

	public void start(Instant at) {
		this.status = AgentRunStatus.RUNNING;
		this.startedAt = at;
	}

	/** Progress counters, written after every step. */
	public void progress(int stepCount, int aiCalls, int toolInvocations, int tokensUsed, boolean tokensEstimated,
			BigDecimal cost, String currency) {
		this.stepCount = stepCount;
		this.aiCalls = aiCalls;
		this.toolInvocations = toolInvocations;
		this.tokensUsed = tokensUsed;
		this.tokensEstimated = tokensEstimated;
		this.estimatedCost = cost;
		this.currency = currency;
	}

	public void finish(AgentRunStatus status, Instant at, boolean partial, String budgetReason, String failureReason,
			String reportJson, String ledgerHash) {
		this.status = status;
		this.completedAt = at;
		this.partial = partial;
		this.budgetReason = budgetReason;
		this.failureReason = failureReason;
		this.reportJson = reportJson;
		this.ledgerHash = ledgerHash;
	}

	/** Sets the ledger hash after {@link #finish}; it commits to the final status and counters. */
	public void seal(String ledgerHash) {
		this.ledgerHash = ledgerHash;
	}

	public void requestCancel() {
		this.cancelRequested = true;
	}

	public UUID getId() {
		return id;
	}

	public UUID getRepositoryId() {
		return repositoryId;
	}

	public UUID getSnapshotId() {
		return snapshotId;
	}

	public UUID getAnalysisRunId() {
		return analysisRunId;
	}

	public InvestigationType getType() {
		return type;
	}

	public AgentRunStatus getStatus() {
		return status;
	}

	public Instant getRequestedAt() {
		return requestedAt;
	}

	public Instant getStartedAt() {
		return startedAt;
	}

	public Instant getCompletedAt() {
		return completedAt;
	}

	public String getProviderPreference() {
		return providerPreference;
	}

	public boolean isHostedPermitted() {
		return hostedPermitted;
	}

	public int getMaxAiCalls() {
		return maxAiCalls;
	}

	public int getMaxTokens() {
		return maxTokens;
	}

	public int getMaxToolInvocations() {
		return maxToolInvocations;
	}

	public long getMaxDurationMs() {
		return maxDurationMs;
	}

	public int getAiCalls() {
		return aiCalls;
	}

	public int getTokensUsed() {
		return tokensUsed;
	}

	public boolean isTokensEstimated() {
		return tokensEstimated;
	}

	public int getToolInvocations() {
		return toolInvocations;
	}

	public BigDecimal getEstimatedCost() {
		return estimatedCost;
	}

	public String getCurrency() {
		return currency;
	}

	public int getSpecialistCount() {
		return specialistCount;
	}

	public int getStepCount() {
		return stepCount;
	}

	public boolean isPartial() {
		return partial;
	}

	public String getBudgetReason() {
		return budgetReason;
	}

	public String getFailureReason() {
		return failureReason;
	}

	public boolean isCancelRequested() {
		return cancelRequested;
	}

	public String getReportJson() {
		return reportJson;
	}

	public String getLedgerHash() {
		return ledgerHash;
	}

}
