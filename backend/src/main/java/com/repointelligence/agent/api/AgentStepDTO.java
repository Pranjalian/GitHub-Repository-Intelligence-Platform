package com.repointelligence.agent.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** One audited step as the audit trail shows it. All text is the stored, secret-redacted version. */
public record AgentStepDTO(UUID id, int ordinal, String role, String roleTitle, String toolId, String engine, String status,
		boolean writeAction, Instant startedAt, long offsetMs, long durationMs, Object inputs, Object output,
		String outputText, List<Object> evidence, List<String> warnings, Object ai, Integer inputTokens, Integer outputTokens,
		boolean tokensEstimated, String prevHash, String recordHash) {
}
