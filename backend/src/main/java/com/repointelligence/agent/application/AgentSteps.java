package com.repointelligence.agent.application;

import com.repointelligence.agent.domain.AgentRun;
import com.repointelligence.agent.domain.AgentRunStatus;
import com.repointelligence.agent.domain.AgentStep;
import com.repointelligence.agent.domain.AgentStepStatus;
import com.repointelligence.agent.domain.SpecialistRole;
import com.repointelligence.agent.domain.StepEngine;
import com.repointelligence.agent.infrastructure.AgentRunRepository;
import com.repointelligence.agent.infrastructure.AgentStepRepository;
import com.repointelligence.agent.tools.AgentTool;
import com.repointelligence.agent.tools.AgentToolRegistry;
import com.repointelligence.agent.tools.ToolOutcome;
import com.repointelligence.agent.tools.ToolRejectedException;
import com.repointelligence.ai.application.AIGateway;
import com.repointelligence.ai.application.GatewayRequest;
import com.repointelligence.ai.application.GatewayResult;
import com.repointelligence.ai.application.TokenEstimator;
import com.repointelligence.ai.prompt.EvidenceBlock;
import com.repointelligence.ai.prompt.PromptAssembler;
import com.repointelligence.ai.prompt.PromptTemplate;
import com.repointelligence.ai.provider.AIProperties;
import com.repointelligence.ai.provider.AIStatus;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs and records the steps of an investigation: every tool call and every AI call goes through here, so
 * every one is authorised, counted against the budgets, timed, redacted and written to the hash chain. A budget
 * or a cancellation unwinds the workflow with {@link RunStopped}; a failing tool or model is recorded and
 * answered with {@code null}, never thrown.
 */
@Component
class AgentSteps {

	private final AgentToolRegistry registry;

	private final AgentRunRepository runs;

	private final AgentStepRepository steps;

	private final AIGateway gateway;

	private final TransactionTemplate transactions;

	private final Clock clock;

	private final TokenEstimator estimator;

	AgentSteps(AgentToolRegistry registry, AgentRunRepository runs, AgentStepRepository steps, AIGateway gateway,
			TransactionTemplate transactions, Clock clock, AIProperties aiProperties) {
		this.registry = registry;
		this.runs = runs;
		this.steps = steps;
		this.gateway = gateway;
		this.transactions = transactions;
		this.clock = clock;
		this.estimator = new TokenEstimator(aiProperties.tokenEstimate().charsPerToken());
	}

	/** The result of an AI step: the gateway answer and the ordinal of the step that recorded it. */
	record AiOutcome(GatewayResult result, int ordinal) {

		boolean ok() {
			return result != null && result.status() == AIStatus.OK;
		}

	}

	// ── tools ────────────────────────────────────────────────────────────────────────────────────

	/** Runs an allowed tool; null when it was refused or failed (the step says why). */
	ToolOutcome tool(RunContext ctx, SpecialistRole role, String toolId, Map<String, String> arguments) {
		checkLimits(ctx, true);
		Instant started = clock.instant();
		long t0 = System.nanoTime();
		AgentTool tool;
		try {
			tool = registry.authorize(role, toolId, arguments);
		}
		catch (ToolRejectedException ex) {
			record(ctx, role, String.valueOf(toolId), StepEngine.DETERMINISTIC, AgentStepStatus.REJECTED, started, 0,
					arguments, Map.of("rejected", ex.getMessage()), ex.getMessage(), List.of(), List.of(ex.getMessage()), null,
					null, null, false);
			return null;
		}
		ctx.toolInvocations++;
		try {
			ToolOutcome outcome = tool.execute(ctx.tool, arguments);
			List<String> warnings = outcome.warnings() == null ? List.of() : outcome.warnings();
			record(ctx, role, toolId, StepEngine.DETERMINISTIC,
					warnings.isEmpty() ? AgentStepStatus.SUCCESS : AgentStepStatus.WARN, started, elapsed(t0), arguments,
					outcome.auditData(), outcome.summary(), outcome.evidence(), warnings, null, null, null, false);
			return outcome;
		}
		catch (RuntimeException ex) {
			String reason = ex.getClass().getSimpleName() + (ex.getMessage() == null ? "" : ": " + ex.getMessage());
			record(ctx, role, toolId, StepEngine.DETERMINISTIC, AgentStepStatus.FAILED, started, elapsed(t0), arguments,
					Map.of("error", AuditJson.text(reason, 300)), AuditJson.text(reason, 300), List.of(),
					List.of(AuditJson.text(reason, 300)), null, null, null, false);
			return null;
		}
	}

	/** Records a call that was proposed (by a model) and refused by the backend without running anything. */
	void rejected(RunContext ctx, SpecialistRole role, String toolId, Map<String, String> arguments, String reason) {
		record(ctx, role, toolId, StepEngine.DETERMINISTIC, AgentStepStatus.REJECTED, clock.instant(), 0, arguments,
				Map.of("rejected", reason), reason, List.of(), List.of(reason), null, null, null, false);
	}

	/** Records an orchestrator step that is plain code (correlation, ranking). */
	void recordOrchestrator(RunContext ctx, String toolId, Object inputs, Object output, String summary) {
		record(ctx, SpecialistRole.ORCHESTRATOR, toolId, StepEngine.DETERMINISTIC, AgentStepStatus.SUCCESS, clock.instant(),
				0, inputs, output, summary, List.of(), List.of(), null, null, null, false);
	}

	/** Records a role that did not run (budget, cancellation) so the trail shows what was skipped and why. */
	void skipped(RunContext ctx, SpecialistRole role, String toolId, String reason) {
		record(ctx, role, toolId, StepEngine.DETERMINISTIC, AgentStepStatus.SKIPPED, clock.instant(), 0, Map.of(),
				Map.of("skipped", reason), reason, List.of(), List.of(reason), null, null, null, false);
	}

	// ── AI ───────────────────────────────────────────────────────────────────────────────────────

	/**
	 * One AI call through the gateway, inside the run's budgets. Null when AI is not going to run (the reason is
	 * in the trail, once); the deterministic result never depends on it.
	 */
	AiOutcome ai(RunContext ctx, SpecialistRole role, PromptTemplate template, List<EvidenceBlock> evidence,
			Map<String, Object> inputs) {
		checkLimits(ctx, false);
		if (ctx.aiOff) {
			return null;
		}
		Instant started = clock.instant();
		String toolId = "ai." + template.feature();
		if (ctx.aiCalls >= ctx.maxAiCalls) {
			capReached(ctx, role, toolId, started,
					"AI call cap reached: " + ctx.aiCalls + " of " + ctx.maxAiCalls + " calls used.");
			return null;
		}
		int reserve = template.maxOutputTokens()
				+ evidence.stream().mapToInt(b -> estimator.estimate(b.text())).sum() + 400;
		if (ctx.tokens + reserve > ctx.maxTokens) {
			capReached(ctx, role, toolId, started, "AI token cap reached: " + ctx.tokens + " of " + ctx.maxTokens
					+ " tokens used and this call needs about " + reserve + ".");
			return null;
		}
		AgentRun run = ctx.run;
		GatewayRequest.CallBudget budget = new GatewayRequest.CallBudget("agent:" + ctx.runId, ctx.maxAiCalls,
				() -> ctx.aiCalls, "The investigation's AI call cap (" + ctx.maxAiCalls + ") is reached.");
		long t0 = System.nanoTime();
		GatewayResult result = gateway.execute(new GatewayRequest(template, evidence, run.getRepositoryId(),
				run.getSnapshotId(), ctx.tool.analysisRunId(), ctx.tool.commitSha(), run.getProviderPreference(),
				run.isHostedPermitted(), budget));
		long duration = elapsed(t0);
		List<Object> evidenceJson = new ArrayList<>();
		for (EvidenceBlock block : result.evidence()) {
			Map<String, Object> ref = new LinkedHashMap<>();
			ref.put("id", block.id());
			ref.put("kind", block.kind());
			ref.put("filePath", block.filePath());
			ref.put("startLine", block.startLine());
			ref.put("endLine", block.endLine());
			ref.put("sourceUrl", block.sourceUrl());
			ref.put("truncated", block.truncated());
			evidenceJson.add(ref);
		}
		Map<String, Object> aiInfo = new LinkedHashMap<>();
		aiInfo.put("status", result.status().name());
		aiInfo.put("provider", result.provider());
		aiInfo.put("model", result.model());
		aiInfo.put("promptVersion", result.promptVersion());
		aiInfo.put("temperature", template.temperature());
		aiInfo.put("promptHash", AuditHasher.hash(PromptAssembler.system(template) + "\n"
				+ PromptAssembler.user(template, result.evidence())));
		aiInfo.put("cache", result.fromCache() ? "HIT" : "MISS");
		aiInfo.put("withheldLines", result.withheldLines());
		aiInfo.put("fallbackProvider", result.fallback());
		GatewayResult.Usage usage = result.usage();
		Integer in = null;
		Integer out = null;
		boolean estimated = false;
		if (usage != null) {
			in = usage.inputTokens() != null ? usage.inputTokens() : (Integer) usage.estimatedInputTokens();
			out = usage.outputTokens() != null ? usage.outputTokens() : usage.estimatedOutputTokens();
			estimated = usage.estimated();
			aiInfo.put("evidenceTokensEstimated", usage.estimatedInputTokens());
			aiInfo.put("latencyMs", usage.latencyMs());
		}
		if (result.status() == AIStatus.UNAVAILABLE) {
			ctx.aiOff = true;
			ctx.aiOffReason = result.detail();
			record(ctx, role, toolId, StepEngine.AI, AgentStepStatus.SKIPPED, started, duration, inputs,
					Map.of("skipped", String.valueOf(result.detail())), String.valueOf(result.detail()), List.of(),
					List.of(String.valueOf(result.detail())), aiInfo, null, null, false);
			return null;
		}
		boolean called = usage != null;
		if (called) {
			ctx.aiCalls++;
			ctx.tokens += usage.totalTokens();
			ctx.tokensEstimated |= usage.estimated();
			if (usage.estimatedCost() != null) {
				ctx.cost = (ctx.cost == null ? BigDecimal.ZERO : ctx.cost).add(usage.estimatedCost());
				ctx.currency = usage.currency();
			}
		}
		boolean ok = result.status() == AIStatus.OK;
		Object output = ok ? (result.structured() != null ? result.structured() : Map.of("text", result.content()))
				: Map.of("status", result.status().name(), "detail", String.valueOf(result.detail()));
		String text = ok ? textOf(result) : String.valueOf(result.detail());
		List<String> warnings = new ArrayList<>(result.warnings());
		if (!ok) {
			warnings.add(String.valueOf(result.detail()));
		}
		int ordinal = record(ctx, role, toolId, StepEngine.AI,
				ok ? (warnings.isEmpty() ? AgentStepStatus.SUCCESS : AgentStepStatus.WARN)
						: result.status() == AIStatus.SKIPPED ? AgentStepStatus.SKIPPED : AgentStepStatus.FAILED,
				started, duration, inputs, output, text, evidenceJson, warnings, aiInfo, called ? in : null,
				called ? out : null, called && estimated);
		if (result.status() == AIStatus.SKIPPED) {
			ctx.aiCapReached = true;
		}
		return new AiOutcome(result, ordinal);
	}

	private void capReached(RunContext ctx, SpecialistRole role, String toolId, Instant started, String reason) {
		ctx.aiOff = true;
		ctx.aiOffReason = reason;
		ctx.aiCapReached = true;
		record(ctx, role, toolId, StepEngine.AI, AgentStepStatus.SKIPPED, started, 0, Map.of(), Map.of("skipped", reason),
				reason, List.of(), List.of(reason), null, null, null, false);
	}

	private static String textOf(GatewayResult result) {
		if (result.structured() instanceof Map<?, ?> map) {
			for (String key : List.of("assessment", "summary")) {
				if (map.get(key) instanceof String value) {
					return value;
				}
			}
		}
		return result.content();
	}

	// ── limits ───────────────────────────────────────────────────────────────────────────────────

	/** Throws {@link RunStopped} when the user cancelled or a budget forbids the next step. */
	void checkLimits(RunContext ctx, boolean toolCall) {
		if (runs.findById(ctx.runId).map(AgentRun::isCancelRequested).orElse(false)) {
			throw new RunStopped(AgentRunStatus.CANCELLED, "Cancelled by the user.");
		}
		if (clock.instant().isAfter(ctx.deadline)) {
			throw new RunStopped(AgentRunStatus.BUDGET_REACHED,
					"Time limit reached: the investigation stopped after " + (ctx.run.getMaxDurationMs() / 1000.0) + " s.");
		}
		if (toolCall && ctx.toolInvocations >= ctx.maxToolInvocations) {
			throw new RunStopped(AgentRunStatus.BUDGET_REACHED,
					"Tool invocation cap reached: " + ctx.maxToolInvocations + " tool calls used.");
		}
	}

	// ── recording ────────────────────────────────────────────────────────────────────────────────

	private static long elapsed(long startNanos) {
		return (System.nanoTime() - startNanos) / 1_000_000;
	}

	/** Writes the step (hash-chained to its predecessor) and the run's counters in one transaction. */
	private int record(RunContext ctx, SpecialistRole role, String toolId, StepEngine engine, AgentStepStatus status,
			Instant started, long durationMs, Object inputs, Object output, String outputText, List<?> evidence,
			List<String> warnings, Object ai, Integer inputTokens, Integer outputTokens, boolean tokensEstimated) {
		int ordinal = ++ctx.ordinal;
		AgentStep.Content content = new AgentStep.Content(ctx.runId, ordinal, role, toolId, engine, status, false,
				AuditHasher.storedPrecision(started), durationMs, AuditJson.of(inputs == null ? Map.of() : inputs),
				AuditJson.of(output == null ? Map.of() : output), AuditJson.text(outputText, 4000),
				AuditJson.of(evidence == null ? List.of() : evidence),
				AuditJson.of(warnings == null ? List.of() : warnings), ai == null ? null : AuditJson.of(ai), inputTokens,
				outputTokens, tokensEstimated);
		String hash = AuditHasher.recordHash(content, ctx.prevHash);
		ctx.steps++;
		ctx.note(role, ordinal, toolId);
		transactions.executeWithoutResult(tx -> {
			steps.save(new AgentStep(content, ctx.prevHash, hash));
			runs.findById(ctx.runId)
				.ifPresent(run -> run.progress(ctx.steps, ctx.aiCalls, ctx.toolInvocations, ctx.tokens, ctx.tokensEstimated,
						ctx.cost, ctx.currency));
		});
		ctx.prevHash = hash;
		return ordinal;
	}

}
