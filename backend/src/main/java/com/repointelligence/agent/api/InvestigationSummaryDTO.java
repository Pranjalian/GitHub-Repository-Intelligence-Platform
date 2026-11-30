package com.repointelligence.agent.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A row of the commit's investigation history, and the answer of the start call. */
public record InvestigationSummaryDTO(UUID id, UUID repositoryId, UUID snapshotId, String commitSha, String type,
		String status, boolean partial, String budgetReason, String failureReason, Instant requestedAt, Instant startedAt,
		Instant completedAt, Long durationMs, int specialistCount, int aiCalls, int maxAiCalls, int tokensUsed,
		boolean tokensEstimated, int maxTokens, BigDecimal estimatedCost, String currency) {
}
