package com.repointelligence.agent;

import com.repointelligence.agent.domain.InvestigationType;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code agent.*}: agentic investigations (MVP 6). The deterministic part needs no model; AI calls go through
 * the AI gateway and are bounded by {@code ai.*} as well as by the budgets below.
 *
 * @param types budgets per investigation type, keyed {@code top-risks} / {@code full-review}; a missing type
 * uses the built-in default
 * @param maxConcurrentRuns investigations that run at the same time (the rest wait in the queue)
 * @param queueCapacity investigations that may wait; a request beyond that is refused with 429
 * @param maxFindingsPerCategory findings a tool reads per category (the rest are counted and reported as cut off)
 * @param maxPriorityItems ranked risks in the report
 * @param impactTargets files whose symbols the impact specialist analyses (the top-ranked ones)
 * @param sourceExcerpts source excerpts added to the synthesis step as evidence (0 turns them off)
 * @param excerptLines lines per excerpt
 */
@ConfigurationProperties("agent")
public record AgentProperties(Map<String, Budget> types, @DefaultValue("2") int maxConcurrentRuns,
		@DefaultValue("10") int queueCapacity, @DefaultValue("300") int maxFindingsPerCategory,
		@DefaultValue("10") int maxPriorityItems, @DefaultValue("3") int impactTargets,
		@DefaultValue("3") int sourceExcerpts, @DefaultValue("40") int excerptLines) {

	/** What one investigation may use. The run stops (with a partial report) when any of these is reached. */
	public record Budget(int maxAiCalls, int maxTokens, int maxToolInvocations, Duration maxDuration) {

		public Budget {
			if (maxAiCalls < 0 || maxTokens < 0 || maxToolInvocations < 1 || maxDuration == null
					|| maxDuration.isNegative() || maxDuration.isZero()) {
				throw new IllegalArgumentException("agent budgets must be positive (max-ai-calls and max-tokens may be 0)");
			}
		}

	}

	public AgentProperties {
		if (maxConcurrentRuns < 1 || queueCapacity < 0 || maxFindingsPerCategory < 10 || maxPriorityItems < 1) {
			throw new IllegalArgumentException("invalid agent.* settings");
		}
	}

	public Budget budget(InvestigationType type) {
		Budget configured = types == null ? null : types.get(type.name().toLowerCase(Locale.ROOT).replace('_', '-'));
		if (configured != null) {
			return configured;
		}
		return switch (type) {
			case TOP_RISKS -> new Budget(6, 40_000, 40, Duration.ofMinutes(5));
			case FULL_REVIEW -> new Budget(12, 90_000, 80, Duration.ofMinutes(10));
		};
	}

}
