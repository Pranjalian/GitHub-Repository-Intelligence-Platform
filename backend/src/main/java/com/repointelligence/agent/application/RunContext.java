package com.repointelligence.agent.application;

import com.repointelligence.agent.domain.AgentRun;
import com.repointelligence.agent.domain.AgentRunStatus;
import com.repointelligence.agent.domain.SpecialistRole;
import com.repointelligence.agent.tools.ToolContext;
import com.repointelligence.agent.tools.ToolData;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The mutable state of one running investigation. It is used by one thread only (the run's), so it needs no
 * locking; the database copy of the counters is updated after every step so that progress can be polled.
 */
final class RunContext {

	/** Typed tool results the later specialists and the correlator need. */
	static final class Facts {

		ToolData.ArchitectureData architecture;

		ToolData.TestsData tests;

		ToolData.VulnerabilityData vulnerabilities;

		ToolData.DocsData docs;

		final Map<String, ToolData.ImpactData> impact = new HashMap<>();

		List<String> allUntested = List.of();

	}

	final UUID runId;

	final AgentRun run;

	final ToolContext tool;

	final Instant startedAt;

	final Instant deadline;

	final int maxAiCalls;

	final int maxTokens;

	final int maxToolInvocations;

	final Facts facts = new Facts();

	int ordinal;

	String prevHash = AuditHasher.GENESIS;

	int aiCalls;

	int tokens;

	boolean tokensEstimated;

	int toolInvocations;

	int steps;

	BigDecimal cost;

	String currency;

	/** The first budget or cancellation that stopped work; later steps are skipped. */
	AgentRunStatus stopStatus;

	String stopReason;

	/** AI is not going to run (unavailable, or its call or token cap is reached); the reason is the first one seen. */
	boolean aiOff;

	String aiOffReason;

	boolean aiCapReached;

	final Map<SpecialistRole, List<Integer>> stepOrdinals = new EnumMap<>(SpecialistRole.class);

	final Map<SpecialistRole, List<String>> toolsUsed = new EnumMap<>(SpecialistRole.class);

	RunContext(AgentRun run, ToolContext tool, Instant startedAt) {
		this.run = run;
		this.runId = run.getId();
		this.tool = tool;
		this.startedAt = startedAt;
		this.deadline = startedAt.plusMillis(run.getMaxDurationMs());
		this.maxAiCalls = run.getMaxAiCalls();
		this.maxTokens = run.getMaxTokens();
		this.maxToolInvocations = run.getMaxToolInvocations();
	}

	void note(SpecialistRole role, int ordinal, String toolId) {
		stepOrdinals.computeIfAbsent(role, r -> new ArrayList<>()).add(ordinal);
		List<String> tools = toolsUsed.computeIfAbsent(role, r -> new ArrayList<>());
		if (!tools.contains(toolId)) {
			tools.add(toolId);
		}
	}

	boolean stopped() {
		return stopStatus != null;
	}

	/** True when a budget (not just the user) cut the run short, so the report is partial. */
	boolean partial() {
		return stopStatus != null || aiCapReached;
	}

}
