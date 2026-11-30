package com.repointelligence.ai.application;

import com.repointelligence.ai.prompt.EvidenceBlock;
import com.repointelligence.ai.provider.AIStatus;
import java.time.Instant;
import java.util.List;

/**
 * The gateway's answer. Content is only present for {@link AIStatus#OK}; {@code aiGenerated} is true
 * exactly then. {@code evidence} lists the blocks that were actually sent (after scrubbing and budgeting).
 *
 * @param fallback true when a fallback provider answered instead of the requested one
 * @param warnings e.g. evidence references in the answer that name no evidence block (they are dropped)
 * @param usage what the provider call cost; null when no call was made (not run, skipped, cache hit)
 */
public record GatewayResult(AIStatus status, String content, Object structured, String provider, String model,
		String promptVersion, boolean fromCache, boolean fallback, String detail, List<EvidenceBlock> evidence,
		int withheldLines, List<String> warnings, Instant generatedAt, Usage usage) {

	/**
	 * Tokens and time of the one provider call behind this result. Reported counts are null when the provider
	 * reported none; the estimates are the local ones that were also written to the usage record.
	 */
	public record Usage(Integer inputTokens, Integer outputTokens, int estimatedInputTokens,
			Integer estimatedOutputTokens, long latencyMs, java.math.BigDecimal estimatedCost, String currency) {

		/** Reported total when the provider reported anything, else the local estimate. */
		public int totalTokens() {
			if (inputTokens != null || outputTokens != null) {
				return (inputTokens == null ? 0 : inputTokens) + (outputTokens == null ? 0 : outputTokens);
			}
			return estimatedInputTokens + (estimatedOutputTokens == null ? 0 : estimatedOutputTokens);
		}

		public boolean estimated() {
			return inputTokens == null && outputTokens == null;
		}

	}


	public boolean aiGenerated() {
		return status == AIStatus.OK;
	}

	static GatewayResult notRun(AIStatus status, String promptVersion, String detail) {
		return new GatewayResult(status, null, null, null, null, promptVersion, false, false, detail, List.of(), 0,
				List.of(), null, null);
	}

}
