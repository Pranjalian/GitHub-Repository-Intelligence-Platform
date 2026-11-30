package com.repointelligence.agent.application;

import com.repointelligence.agent.AgentProperties;
import com.repointelligence.agent.api.InvestigationReportDTO;
import com.repointelligence.agent.api.InvestigationReportDTO.AdditionalEvidence;
import com.repointelligence.agent.api.InvestigationReportDTO.AiAssessment;
import com.repointelligence.agent.api.InvestigationReportDTO.Concern;
import com.repointelligence.agent.api.InvestigationReportDTO.PriorityItem;
import com.repointelligence.agent.domain.AgentRun;
import com.repointelligence.agent.domain.AgentRunStatus;
import com.repointelligence.agent.domain.InvestigationType;
import com.repointelligence.agent.domain.SpecialistRole;
import com.repointelligence.agent.infrastructure.AgentRunRepository;
import com.repointelligence.agent.infrastructure.AgentStepRepository;
import com.repointelligence.agent.tools.AgentToolRegistry;
import com.repointelligence.agent.tools.ToolContext;
import com.repointelligence.agent.tools.ToolData.ExcerptData;
import com.repointelligence.agent.tools.ToolData.ScopeData;
import com.repointelligence.agent.tools.ToolOutcome;
import com.repointelligence.ai.prompt.EvidenceBlock;
import com.repointelligence.ai.prompt.PromptTemplate;
import com.repointelligence.ai.prompt.PromptTemplateRegistry;
import com.repointelligence.ai.provider.AIStatus;
import com.repointelligence.common.security.SecretRedactor;
import com.repointelligence.report.api.ConsolidatedReportDTO;
import com.repointelligence.report.application.ReportService;
import com.repointelligence.repository.domain.TrackedRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The investigation workflow, a plain Spring service (no agent framework): confirm scope, run the specialists
 * one after another (deterministic tools first, then at most one bounded AI interpretation each), correlate and
 * rank the findings with the transparent model, optionally ask for one AI synthesis, and assemble the report.
 *
 * <p>Control flow is fixed code. A model never chooses a tool: it can only propose follow-ups, which are checked
 * against the registry's allowlist and schema like any call and recorded either way. Budgets (AI calls, tokens,
 * tool invocations, wall-clock time) and cancellation are checked before every step; when one is reached the
 * remaining work is skipped (and recorded as skipped) and the report is built from what exists, marked partial.
 * Everything is read-only.
 */
@Component
public class AgentOrchestrator {

	private static final Logger log = LoggerFactory.getLogger(AgentOrchestrator.class);

	/** Specialists whose findings are worth a model's interpretation. */
	private static final List<SpecialistRole> AI_ROLES = List.of(SpecialistRole.ARCHITECTURE, SpecialistRole.CODE_QUALITY,
			SpecialistRole.SECURITY, SpecialistRole.PERFORMANCE, SpecialistRole.IMPACT, SpecialistRole.TEST);

	private static final int MAX_FINDING_LINES = 25;

	private final AgentRunRepository runs;

	private final AgentStepRepository stepRepository;

	private final AgentSteps steps;

	private final SpecialistWorkflows workflows;

	private final RiskCorrelator correlator;

	private final ReportAssembler assembler;

	private final ReportService reports;

	private final PromptTemplateRegistry templates;

	private final AgentProperties properties;

	private final TransactionTemplate transactions;

	private final Clock clock;

	public AgentOrchestrator(AgentRunRepository runs, AgentStepRepository stepRepository, AgentSteps steps,
			SpecialistWorkflows workflows, RiskCorrelator correlator, ReportAssembler assembler, ReportService reports,
			PromptTemplateRegistry templates, AgentProperties properties, TransactionTemplate transactions, Clock clock,
			AgentToolRegistry registry) {
		this.runs = runs;
		this.stepRepository = stepRepository;
		this.steps = steps;
		this.workflows = workflows;
		this.correlator = correlator;
		this.assembler = assembler;
		this.reports = reports;
		this.templates = templates;
		this.properties = properties;
		this.transactions = transactions;
		this.clock = clock;
	}

	/** Runs one queued investigation to its end. Never throws: a failure ends the run as FAILED with a reason. */
	public void run(UUID runId) {
		AgentRun run = runs.findById(runId).orElse(null);
		if (run == null || run.getStatus() != AgentRunStatus.QUEUED) {
			return;
		}
		if (run.isCancelRequested()) {
			end(run, null, AgentRunStatus.CANCELLED, true, "Cancelled before it started.", null, null);
			return;
		}
		Instant started = clock.instant();
		transactions.executeWithoutResult(tx -> runs.findById(runId).ifPresent(r -> r.start(started)));
		RunContext ctx = null;
		try {
			ctx = context(runs.findById(runId).orElseThrow(), started);
			execute(ctx);
		}
		catch (RuntimeException ex) {
			log.warn("Investigation {} failed: {}", runId, ex.getClass().getSimpleName());
			fail(runId, ctx, ex.getClass().getSimpleName() + (ex.getMessage() == null ? "" : ": " + ex.getMessage()));
		}
	}

	private RunContext context(AgentRun run, Instant started) {
		record Names(String owner, String repo, String sha) {
		}
		Names names = transactions.execute(tx -> {
			ReportService.ReportScope scope = reports.scope(run.getRepositoryId(), run.getSnapshotId(), run.getAnalysisRunId());
			TrackedRepository repository = scope.snapshot().getRepository();
			return new Names(repository.getOwner(), repository.getName(), scope.snapshot().getCommitSha());
		});
		Supplier<ConsolidatedReportDTO> report = memoize(
				() -> reports.generate(run.getRepositoryId(), run.getSnapshotId(), run.getAnalysisRunId()));
		return new RunContext(run, new ToolContext(run.getRepositoryId(), run.getSnapshotId(), run.getAnalysisRunId(),
				names.owner(), names.repo(), names.sha(), report), started);
	}

	private static <T> Supplier<T> memoize(Supplier<T> supplier) {
		Object[] holder = new Object[1];
		return () -> {
			synchronized (holder) {
				if (holder[0] == null) {
					holder[0] = supplier.get();
				}
				@SuppressWarnings("unchecked")
				T value = (T) holder[0];
				return value;
			}
		};
	}

	// ── workflow ─────────────────────────────────────────────────────────────────────────────────

	private void execute(RunContext ctx) {
		AgentRun run = ctx.run;
		InvestigationType type = run.getType();
		List<SpecialistResult> results = new ArrayList<>();
		List<PriorityItem> priorities = List.of();
		ReportAssembler.Synthesis synthesis = null;
		String synthesisStatus = null;
		String synthesisProvider = null;
		String synthesisModel = null;

		try {
			// 1. confirm scope
			ToolOutcome scope = steps.tool(ctx, SpecialistRole.ORCHESTRATOR, "scope.confirm", Map.of());
			if (scope == null) {
				throw new IllegalStateException("The scope could not be confirmed; see the audit trail.");
			}
			if (!((ScopeData) scope.data()).pinnedRunIsLatest()) {
				throw new IllegalStateException(
						"The snapshot was analysed again while this investigation was queued; start a new investigation.");
			}
		}
		catch (RunStopped stop) {
			stop(ctx, stop);
		}

		// 2. specialists
		for (SpecialistRole role : type.roles()) {
			if (ctx.stopped()) {
				results.add(SpecialistResult.skipped(role, "Not run: " + ctx.stopReason));
				steps.skipped(ctx, role, "specialist." + role.name().toLowerCase(), "Not run: " + ctx.stopReason);
				continue;
			}
			try {
				SpecialistResult result = workflows.investigate(ctx, role, results);
				results.add(result);
				interpret(ctx, result);
			}
			catch (RunStopped stop) {
				stop(ctx, stop);
				if (results.stream().noneMatch(r -> r.role == role)) {
					results.add(SpecialistResult.skipped(role, "Stopped: " + stop.getMessage()));
				}
			}
		}

		// 3. correlate, dedupe, prioritise (pure code, so it also runs after a budget stop)
		List<Signal> signals = new ArrayList<>();
		results.forEach(r -> signals.addAll(r.signals));
		priorities = correlator.rank(signals, ctx.facts);
		steps.recordOrchestrator(ctx, "correlate.rank",
				Map.of("signals", signals.size(), "specialists", results.size()),
				Map.of("ranked", priorities.size(), "model", RiskCorrelator.MODEL.formula()),
				priorities.size() + " risks ranked from " + signals.size() + " signals after deduplication.");

		// 4. one AI synthesis over the ranked result
		if (!ctx.stopped() && !priorities.isEmpty()) {
			try {
				SynthesisOutcome outcome = synthesise(ctx, results, priorities);
				if (outcome != null) {
					synthesis = outcome.synthesis;
					priorities = outcome.priorities;
					synthesisStatus = outcome.status;
					synthesisProvider = outcome.provider;
					synthesisModel = outcome.model;
				}
			}
			catch (RunStopped stop) {
				stop(ctx, stop);
			}
		}

		// 5. report and end
		AgentRunStatus status;
		String reason = null;
		boolean partial = ctx.partial();
		if (ctx.stopStatus == AgentRunStatus.CANCELLED) {
			status = AgentRunStatus.CANCELLED;
			reason = ctx.stopReason;
		}
		else if (partial) {
			status = AgentRunStatus.BUDGET_REACHED;
			reason = ctx.stopReason != null ? ctx.stopReason : ctx.aiOffReason;
		}
		else {
			status = AgentRunStatus.COMPLETED;
		}
		String aiStatus = synthesisStatus != null ? synthesisStatus
				: ctx.aiCapReached ? "SKIPPED" : ctx.aiOff ? "UNAVAILABLE" : ctx.aiCalls > 0 ? "OK" : "UNAVAILABLE";
		String aiReason = ctx.aiOffReason != null && !"OK".equals(aiStatus) ? ctx.aiOffReason
				: ctx.aiCalls == 0 && !ctx.aiOff ? "No AI call was needed or made." : null;
		InvestigationReportDTO report = assembler.assemble(ctx, type, results, priorities, synthesis,
				partial ? reason : null, aiStatus, aiReason, synthesisProvider, synthesisModel);
		end(run, ctx, status, partial, reason, null, report);
	}

	private void stop(RunContext ctx, RunStopped stop) {
		if (ctx.stopStatus == null) {
			ctx.stopStatus = stop.status();
			ctx.stopReason = stop.getMessage();
		}
	}

	// ── AI interpretation of one specialist ──────────────────────────────────────────────────────

	@SuppressWarnings("unchecked")
	private void interpret(RunContext ctx, SpecialistResult result) {
		if (!AI_ROLES.contains(result.role) || !result.usable() || result.items.isEmpty() || ctx.aiOff || ctx.stopped()) {
			return;
		}
		PromptTemplate template = templates.forFeature("investigate-specialist");
		List<EvidenceBlock> evidence = new ArrayList<>();
		evidence.add(new EvidenceBlock(null, "TARGET", null, null, null,
				"SCOPE\nArea: " + result.role.title() + "\nRepository: " + ctx.tool.owner() + "/" + ctx.tool.repo()
						+ "\nCommit: " + ctx.tool.commitSha() + "\nDeterministic status: " + result.status + "\nSummary: "
						+ result.summary,
				null, false));
		StringBuilder findings = new StringBuilder();
		int count = 0;
		for (var item : result.items) {
			if (count++ >= MAX_FINDING_LINES) {
				break;
			}
			findings.append("- [").append(item.severity() == null ? "n/a" : item.severity()).append('/')
				.append(item.confidence()).append("] ").append(item.title()).append(item.ruleId() == null ? "" : " (" + item.ruleId() + ")")
				.append(item.filePath() == null ? "" : " @ " + item.filePath() + (item.line() == null ? "" : ":" + item.line()));
			if (item.detail() != null) {
				findings.append(" -- ").append(item.detail().length() > 200 ? item.detail().substring(0, 200) : item.detail());
			}
			findings.append('\n');
		}
		evidence.add(new EvidenceBlock(null, "FINDINGS", null, null, null, findings.toString(), null, false));
		List<String> facts = new ArrayList<>(result.facts);
		facts.addAll(result.limitations);
		facts.addAll(result.boundaries);
		if (!facts.isEmpty()) {
			evidence.add(new EvidenceBlock(null, "FACTS", null, null, null, String.join("\n", facts), null, false));
		}
		Map<String, Object> inputs = new LinkedHashMap<>();
		inputs.put("role", result.role.name());
		inputs.put("template", template.promptVersion());
		inputs.put("findingsSent", Math.min(count, MAX_FINDING_LINES));
		inputs.put("evidenceBlocks", evidence.size());
		AgentSteps.AiOutcome outcome = steps.ai(ctx, result.role, template, evidence, inputs);
		if (outcome == null || !outcome.ok() || !(outcome.result().structured() instanceof Map<?, ?> map)) {
			return;
		}
		Map<String, Object> answer = (Map<String, Object>) map;
		List<Concern> concerns = new ArrayList<>();
		if (answer.get("concerns") instanceof List<?> list) {
			for (Object o : list) {
				if (o instanceof Map<?, ?> c) {
					concerns.add(new Concern(String.valueOf(c.get("title")), String.valueOf(c.get("explanation"))));
				}
			}
		}
		result.ai = new AiAssessment(String.valueOf(answer.get("assessment")), concerns, outcome.result().provider(),
				outcome.result().model(), outcome.result().usage() == null ? null : outcome.result().usage().latencyMs(),
				outcome.ordinal());
		// proposed follow-ups: checked against the allowlist and schema like any call; refused ones are recorded
		if (answer.get("followUps") instanceof List<?> proposals) {
			int handled = 0;
			for (Object o : proposals) {
				if (handled++ >= 2 || !(o instanceof Map<?, ?> proposal)) {
					continue;
				}
				followUp(ctx, result, String.valueOf(proposal.get("tool")), String.valueOf(proposal.get("target")));
			}
		}
	}

	private void followUp(RunContext ctx, SpecialistResult result, String tool, String target) {
		String argument = "findings.for-file".equals(tool) ? "filePath" : "search.symbol".equals(tool) ? "query" : "target";
		Map<String, String> arguments = Map.of(argument, target == null ? "" : target);
		if (!AgentToolRegistry.FOLLOW_UP_TOOLS.contains(tool)) {
			String why = "Tool '" + (tool.length() > 60 ? tool.substring(0, 60) : tool.replaceAll("[\\x00-\\x1f\\x7f]", " "))
					+ "' is not a permitted follow-up (only read-only lookups are).";
			steps.rejected(ctx, result.role, tool.length() > 64 ? tool.substring(0, 64) : tool, arguments, why);
			result.additional.add(new AdditionalEvidence(shorten(tool), shorten(target), "REJECTED", why, ctx.ordinal));
			return;
		}
		ToolOutcome outcome = steps.tool(ctx, result.role, tool, arguments);
		String summary = outcome == null ? "The follow-up was refused or failed; see the audit trail." : outcome.summary();
		result.additional.add(new AdditionalEvidence(tool, shorten(target), outcome == null ? "REJECTED" : "SUCCESS", summary,
				ctx.ordinal));
	}

	private static String shorten(String text) {
		if (text == null) {
			return "";
		}
		String clean = SecretRedactor.redact(text).replaceAll("[\\x00-\\x1f\\x7f]", " ");
		return clean.length() > 120 ? clean.substring(0, 120) + "..." : clean;
	}

	// ── AI synthesis ─────────────────────────────────────────────────────────────────────────────

	private record SynthesisOutcome(ReportAssembler.Synthesis synthesis, List<PriorityItem> priorities, String status,
			String provider, String model) {
	}

	@SuppressWarnings("unchecked")
	private SynthesisOutcome synthesise(RunContext ctx, List<SpecialistResult> results, List<PriorityItem> priorities) {
		if (ctx.aiOff) {
			return null;
		}
		PromptTemplate template = templates.forFeature("investigate-synthesis");
		List<EvidenceBlock> evidence = new ArrayList<>();
		evidence.add(new EvidenceBlock(null, "TARGET", null, null, null,
				"Investigation of " + ctx.tool.owner() + "/" + ctx.tool.repo() + " at commit " + ctx.tool.commitSha()
						+ " (" + ctx.run.getType() + ")",
				null, false));
		StringBuilder risks = new StringBuilder();
		for (PriorityItem item : priorities) {
			risks.append("Rank ").append(item.rank()).append(" | score ").append(item.score()).append('/').append(item.maxScore())
				.append(" | ").append(item.severity()).append(" | ").append(item.area()).append(" | ").append(item.title());
			if (item.evidence().filePath() != null) {
				risks.append(" | ").append(item.evidence().filePath())
					.append(item.evidence().line() == null ? "" : ":" + item.evidence().line());
			}
			risks.append(" | ").append(item.evidence().occurrences()).append(" occurrence(s) | factors: ");
			item.criteria().stream().filter(c -> c.points() > 0).forEach(c -> risks.append(c.label()).append('=').append(c.points()).append(' '));
			risks.append('\n');
		}
		evidence.add(new EvidenceBlock(null, "RISKS", null, null, null, risks.toString(), null, false));
		StringBuilder specialists = new StringBuilder();
		for (SpecialistResult r : results) {
			specialists.append(r.role.title()).append(": ").append(r.status).append(" -- ").append(r.summary).append('\n');
		}
		evidence.add(new EvidenceBlock(null, "SPECIALISTS", null, null, null, specialists.toString(), null, false));
		// a few source excerpts of the top risks, read through the audited excerpt tool
		int excerpts = 0;
		for (PriorityItem item : priorities) {
			if (excerpts >= properties.sourceExcerpts() || ctx.stopped()) {
				break;
			}
			if (item.evidence().filePath() == null || item.evidence().line() == null) {
				continue;
			}
			int start = Math.max(1, item.evidence().line() - 5);
			ToolOutcome outcome = steps.tool(ctx, SpecialistRole.ORCHESTRATOR, "source.excerpt",
					Map.of("filePath", item.evidence().filePath(), "startLine", String.valueOf(start), "endLine",
							String.valueOf(start + properties.excerptLines() - 1)));
			if (outcome != null && outcome.data() instanceof ExcerptData data && data.available()) {
				evidence.add(new EvidenceBlock(null, "SOURCE", data.filePath(), data.startLine(), data.endLine(), data.text(),
						item.evidence().sourceUrl(), false));
				excerpts++;
			}
		}
		Map<String, Object> inputs = new LinkedHashMap<>();
		inputs.put("template", template.promptVersion());
		inputs.put("risks", priorities.size());
		inputs.put("sourceExcerpts", excerpts);
		AgentSteps.AiOutcome outcome = steps.ai(ctx, SpecialistRole.ORCHESTRATOR, template, evidence, inputs);
		if (outcome == null) {
			return null;
		}
		var result = outcome.result();
		String status = result.status().name();
		if (!outcome.ok() || !(result.structured() instanceof Map<?, ?> map)) {
			return new SynthesisOutcome(null, priorities, status, result.provider(), result.model());
		}
		Map<String, Object> answer = (Map<String, Object>) map;
		List<PriorityItem> annotated = new ArrayList<>(priorities);
		if (answer.get("priorityNotes") instanceof List<?> notes) {
			for (Object o : notes) {
				if (o instanceof Map<?, ?> note && note.get("rank") instanceof Number rank && note.get("note") instanceof String text) {
					int index = rank.intValue() - 1;
					// a note can only annotate a rank that exists; it never changes order, score or severity
					if (index >= 0 && index < annotated.size() && annotated.get(index).aiNote() == null) {
						PriorityItem p = annotated.get(index);
						annotated.set(index, new PriorityItem(p.rank(), p.score(), p.maxScore(), p.severity(), p.area(),
								p.alsoFlaggedBy(), p.title(), p.description(), p.evidence(), p.remedy(), p.criteria(),
								p.links(), text));
					}
				}
			}
		}
		ReportAssembler.Synthesis synthesis = new ReportAssembler.Synthesis(String.valueOf(answer.get("summary")),
				strings(answer.get("nextSteps")), strings(answer.get("uncertainties")), result.provider(), result.model(),
				result.usage() == null ? null : result.usage().latencyMs(), result.fromCache(), outcome.ordinal());
		return new SynthesisOutcome(synthesis, annotated, AIStatus.OK.name(), result.provider(), result.model());
	}

	private static List<String> strings(Object value) {
		List<String> out = new ArrayList<>();
		if (value instanceof List<?> list) {
			list.forEach(o -> out.add(String.valueOf(o)));
		}
		return out;
	}

	// ── ending ───────────────────────────────────────────────────────────────────────────────────

	private void end(AgentRun run, RunContext ctx, AgentRunStatus status, boolean partial, String reason, String failure,
			InvestigationReportDTO report) {
		String reportJson = report == null ? null : AuditJson.report(report);
		transactions.executeWithoutResult(tx -> {
			AgentRun row = runs.findById(run.getId()).orElseThrow();
			if (ctx != null) {
				row.progress(ctx.steps, ctx.aiCalls, ctx.toolInvocations, ctx.tokens, ctx.tokensEstimated, ctx.cost,
						ctx.currency);
			}
			row.finish(status, clock.instant(), partial, status == AgentRunStatus.BUDGET_REACHED || partial ? reason : null,
					failure, reportJson, null);
			long count = stepRepository.countByRunId(row.getId());
			row.seal(AuditHasher.ledgerHash(row, (int) count, ctx == null ? AuditHasher.GENESIS : ctx.prevHash));
		});
	}

	private void fail(UUID runId, RunContext ctx, String reason) {
		AgentRun run = runs.findById(runId).orElse(null);
		if (run == null) {
			return;
		}
		end(run, ctx, AgentRunStatus.FAILED, false, null, AuditJson.text(reason, 500), null);
	}

}
