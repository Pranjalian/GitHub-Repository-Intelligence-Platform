package com.repointelligence.agent.api;

import java.util.List;
import java.util.Map;

/**
 * A page of the audit trail with the numbers the audit screen shows. {@code roleCounts} and the totals ignore
 * the filters, so the filter chips can show how many events each specialist has.
 */
public record AuditPageDTO(List<AgentStepDTO> items, int page, int size, long totalElements, int totalPages,
		long totalSteps, long aiSteps, long writeInvocations, long totalDurationMs, int tokens, boolean tokensEstimated,
		Map<String, Long> roleCounts, String ledgerHash, Boolean chainVerified, long verifiedSteps) {
}
