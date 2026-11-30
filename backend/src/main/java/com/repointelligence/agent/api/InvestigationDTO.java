package com.repointelligence.agent.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * An investigation: its status and budgets, one progress row per step so far, and the report once the run has
 * ended. {@code chainVerified} is recomputed from the stored steps on every read; it is null while the run is
 * still going (the ledger hash exists only after the end). The audit is a hash chain, not a signature.
 */
public record InvestigationDTO(UUID id, UUID repositoryId, UUID snapshotId, String commitSha, String type,
		String typeTitle, String status, boolean partial, String budgetReason, String failureReason, boolean cancelRequested,
		Instant requestedAt, Instant startedAt, Instant completedAt, Long durationMs, Budgets budgets, Usage usage,
		List<Progress> progress, InvestigationReportDTO report, String ledgerHash, Boolean chainVerified, String provider) {

	/** The caps in force for this run (a copy of the configuration when it was requested). */
	public record Budgets(int maxAiCalls, int maxTokens, int maxToolInvocations, long maxDurationMs) {
	}

	public record Usage(int aiCalls, int tokensUsed, boolean tokensEstimated, int toolInvocations, int steps,
			BigDecimal estimatedCost, String currency, int writeInvocations) {
	}

	/** One specialist's progress: QUEUED until its first step, RUNNING while it works, then its outcome. */
	public record Progress(String role, int number, String title, String status, int steps, long durationMs,
			List<String> tools, int tokens) {
	}

}
