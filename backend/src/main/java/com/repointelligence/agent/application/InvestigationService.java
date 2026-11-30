package com.repointelligence.agent.application;

import com.repointelligence.agent.AgentProperties;
import com.repointelligence.agent.api.AgentStepDTO;
import com.repointelligence.agent.api.AuditPageDTO;
import com.repointelligence.agent.api.InvestigationDTO;
import com.repointelligence.agent.api.InvestigationReportDTO;
import com.repointelligence.agent.api.InvestigationSummaryDTO;
import com.repointelligence.agent.api.InvestigationTypeDTO;
import com.repointelligence.agent.api.StartInvestigationRequestDTO;
import com.repointelligence.agent.domain.AgentRun;
import com.repointelligence.agent.domain.AgentRunStatus;
import com.repointelligence.agent.domain.AgentStep;
import com.repointelligence.agent.domain.AgentStepStatus;
import com.repointelligence.agent.domain.InvestigationType;
import com.repointelligence.agent.domain.SpecialistRole;
import com.repointelligence.agent.domain.StepEngine;
import com.repointelligence.agent.infrastructure.AgentRunRepository;
import com.repointelligence.agent.infrastructure.AgentStepRepository;
import com.repointelligence.ai.provider.AIProperties;
import com.repointelligence.common.exception.ConflictException;
import com.repointelligence.common.exception.ResourceNotFoundException;
import com.repointelligence.common.exception.TooManyJobsException;
import com.repointelligence.report.application.ReportService;
import com.repointelligence.repository.domain.TrackedRepository;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * Starts, reads, cancels and exports investigations. Every read is scoped: an investigation belongs to one
 * repository and one snapshot, and a start request resolves the snapshot exactly like the report endpoints
 * (404 unless it belongs to the repository and has a completed analysis).
 */
@Service
public class InvestigationService {

	private static final Logger log = LoggerFactory.getLogger(InvestigationService.class);

	private static final Set<AgentRunStatus> ACTIVE = Set.of(AgentRunStatus.QUEUED, AgentRunStatus.RUNNING);

	private final AgentRunRepository runs;

	private final AgentStepRepository steps;

	private final AgentOrchestrator orchestrator;

	private final ReportService reports;

	private final AgentProperties properties;

	private final AIProperties aiProperties;

	private final ThreadPoolTaskExecutor executor;

	private final TransactionTemplate transactions;

	private final Clock clock;

	public InvestigationService(AgentRunRepository runs, AgentStepRepository steps, AgentOrchestrator orchestrator,
			ReportService reports, AgentProperties properties, AIProperties aiProperties,
			@Qualifier("agentRunExecutor") ThreadPoolTaskExecutor executor, TransactionTemplate transactions, Clock clock) {
		this.runs = runs;
		this.steps = steps;
		this.orchestrator = orchestrator;
		this.reports = reports;
		this.properties = properties;
		this.aiProperties = aiProperties;
		this.executor = executor;
		this.transactions = transactions;
		this.clock = clock;
	}

	// ── types ────────────────────────────────────────────────────────────────────────────────────

	public List<InvestigationTypeDTO> types() {
		List<InvestigationTypeDTO> types = new ArrayList<>();
		for (InvestigationType type : InvestigationType.values()) {
			AgentProperties.Budget budget = properties.budget(type);
			List<String> scope = type == InvestigationType.FULL_REVIEW ? List.of("All 8 specialists")
					: type.roles().stream().map(SpecialistRole::title).toList();
			types.add(new InvestigationTypeDTO(type.name(), type.title(), type.tag(), type.description(),
					type == InvestigationType.TOP_RISKS,
					type.roles().stream().map(r -> new InvestigationTypeDTO.Role(r.name(), r.number(), r.title())).toList(),
					new InvestigationTypeDTO.Budget(budget.maxAiCalls(), budget.maxTokens(), budget.maxToolInvocations(),
							budget.maxDuration().toSeconds()),
					scope));
		}
		return types;
	}

	// ── start ────────────────────────────────────────────────────────────────────────────────────

	public InvestigationSummaryDTO start(UUID repositoryId, UUID snapshotId, StartInvestigationRequestDTO request) {
		AgentRun run = transactions.execute(tx -> {
			ReportService.ReportScope scope = reports.scope(repositoryId, snapshotId, null);
			if (runs.existsBySnapshotIdAndStatusIn(snapshotId, ACTIVE)) {
				throw new ConflictException("An investigation of this snapshot is already queued or running.");
			}
			TrackedRepository repository = scope.snapshot().getRepository();
			boolean hosted = "public".equalsIgnoreCase(repository.getVisibility())
					|| aiProperties.allowHostedForPrivateRepositories();
			AgentProperties.Budget budget = properties.budget(request.type());
			String provider = request.provider() == null || request.provider().isBlank() ? null : request.provider().strip();
			return runs.save(new AgentRun(repositoryId, snapshotId, scope.run().getId(), request.type(), clock.instant(),
					provider, hosted, budget.maxAiCalls(), budget.maxTokens(), budget.maxToolInvocations(),
					budget.maxDuration().toMillis()));
		});
		UUID id = run.getId();
		try {
			executor.execute(() -> orchestrator.run(id));
		}
		catch (TaskRejectedException ex) {
			transactions.executeWithoutResult(tx -> runs.findById(id).ifPresent(r -> r.finish(AgentRunStatus.FAILED,
					clock.instant(), false, null, "Too many investigations are waiting; try again later.", null, null)));
			throw new TooManyJobsException("Too many investigations are waiting; try again later.");
		}
		return summary(run, snapshotCommit(snapshotId, run));
	}

	/** Investigations that were queued or running when the application stopped cannot resume; say so. */
	@EventListener(ApplicationReadyEvent.class)
	public void failInterruptedRuns() {
		transactions.executeWithoutResult(tx -> {
			for (AgentRun run : runs.findByStatusIn(ACTIVE)) {
				long count = steps.countByRunId(run.getId());
				String last = steps.findByRunIdOrderByOrdinalAsc(run.getId())
					.stream()
					.reduce((a, b) -> b)
					.map(AgentStep::getRecordHash)
					.orElse(AuditHasher.GENESIS);
				run.finish(AgentRunStatus.FAILED, clock.instant(), true, null,
						"Interrupted by an application restart; start the investigation again.", null, null);
				run.seal(AuditHasher.ledgerHash(run, (int) count, last));
				log.info("Investigation {} was interrupted by a restart", run.getId());
			}
		});
	}

	// ── read ─────────────────────────────────────────────────────────────────────────────────────

	public List<InvestigationSummaryDTO> history(UUID repositoryId, UUID snapshotId) {
		// 404 for a snapshot of another repository, even before there is any history
		transactions.executeWithoutResult(tx -> reports.scope(repositoryId, snapshotId, null));
		String sha = transactions.execute(tx -> reports.scope(repositoryId, snapshotId, null).snapshot().getCommitSha());
		return runs.findByRepositoryIdAndSnapshotIdOrderByRequestedAtDesc(repositoryId, snapshotId)
			.stream()
			.map(r -> summary(r, sha))
			.toList();
	}

	public InvestigationDTO get(UUID id) {
		AgentRun run = find(id);
		List<AgentStep> all = steps.findByRunIdOrderByOrdinalAsc(id);
		InvestigationReportDTO report = null;
		if (run.getReportJson() != null) {
			report = AuditJson.JSON.readValue(run.getReportJson(), InvestigationReportDTO.class);
		}
		int writes = (int) all.stream().filter(AgentStep::isWriteAction).count();
		String sha = snapshotCommit(run.getSnapshotId(), run);
		return new InvestigationDTO(run.getId(), run.getRepositoryId(), run.getSnapshotId(), sha, run.getType().name(),
				run.getType().title(), run.getStatus().name(), run.isPartial(), run.getBudgetReason(), run.getFailureReason(),
				run.isCancelRequested(), run.getRequestedAt(), run.getStartedAt(), run.getCompletedAt(), duration(run),
				new InvestigationDTO.Budgets(run.getMaxAiCalls(), run.getMaxTokens(), run.getMaxToolInvocations(),
						run.getMaxDurationMs()),
				new InvestigationDTO.Usage(run.getAiCalls(), run.getTokensUsed(), run.isTokensEstimated(),
						run.getToolInvocations(), run.getStepCount(), run.getEstimatedCost(), run.getCurrency(), writes),
				progress(run, all, report), report, run.getLedgerHash(), AuditHasher.verify(run, all),
				run.getProviderPreference());
	}

	private List<InvestigationDTO.Progress> progress(AgentRun run, List<AgentStep> all, InvestigationReportDTO report) {
		Map<SpecialistRole, List<AgentStep>> byRole = new EnumMap<>(SpecialistRole.class);
		all.forEach(s -> byRole.computeIfAbsent(s.getRole(), r -> new ArrayList<>()).add(s));
		SpecialistRole current = all.isEmpty() ? null : all.get(all.size() - 1).getRole();
		List<InvestigationDTO.Progress> rows = new ArrayList<>();
		for (SpecialistRole role : run.getType().roles()) {
			List<AgentStep> own = byRole.getOrDefault(role, List.of());
			String status;
			if (own.isEmpty()) {
				status = run.getStatus().terminal() ? "SKIPPED" : "QUEUED";
			}
			else if (!run.getStatus().terminal() && role == current) {
				status = "RUNNING";
			}
			else if (own.stream().allMatch(s -> s.getStatus() == AgentStepStatus.SKIPPED)) {
				status = "SKIPPED";
			}
			else if (own.stream().filter(s -> s.getEngine() == StepEngine.DETERMINISTIC).allMatch(s -> s.getStatus() == AgentStepStatus.FAILED)
					&& own.stream().anyMatch(s -> s.getEngine() == StepEngine.DETERMINISTIC)) {
				status = "FAILED";
			}
			else {
				status = "COMPLETED";
			}
			int tokens = own.stream()
				.mapToInt(s -> (s.getInputTokens() == null ? 0 : s.getInputTokens()) + (s.getOutputTokens() == null ? 0 : s.getOutputTokens()))
				.sum();
			rows.add(new InvestigationDTO.Progress(role.name(), role.number(), role.title(), status, own.size(),
					own.stream().mapToLong(AgentStep::getDurationMs).sum(),
					own.stream().map(AgentStep::getToolId).distinct().toList(), tokens));
		}
		return rows;
	}

	// ── audit ────────────────────────────────────────────────────────────────────────────────────

	public AuditPageDTO audit(UUID id, String role, String engine, String q, int page, int size) {
		AgentRun run = find(id);
		List<AgentStep> all = steps.findByRunIdOrderByOrdinalAsc(id);
		Map<String, Long> roleCounts = new LinkedHashMap<>();
		all.forEach(s -> roleCounts.merge(s.getRole().name(), 1L, Long::sum));
		String needle = q == null ? "" : q.strip().toLowerCase(Locale.ROOT);
		List<AgentStep> filtered = all.stream()
			.filter(s -> role == null || role.isBlank() || s.getRole().name().equalsIgnoreCase(role))
			.filter(s -> engine == null || engine.isBlank() || s.getEngine().name().equalsIgnoreCase(engine))
			.filter(s -> needle.isEmpty() || (s.getToolId() + " " + s.getInputsJson() + " " + s.getOutputText())
				.toLowerCase(Locale.ROOT)
				.contains(needle))
			.toList();
		int from = Math.min(filtered.size(), page * size);
		List<AgentStepDTO> items = filtered.subList(from, Math.min(filtered.size(), from + size))
			.stream()
			.map(s -> toDto(run, s))
			.toList();
		Boolean verified = AuditHasher.verify(run, all);
		int tokens = all.stream()
			.mapToInt(s -> (s.getInputTokens() == null ? 0 : s.getInputTokens()) + (s.getOutputTokens() == null ? 0 : s.getOutputTokens()))
			.sum();
		return new AuditPageDTO(items, page, size, filtered.size(), (int) Math.ceil(filtered.size() / (double) size),
				all.size(), all.stream().filter(s -> s.getEngine() == StepEngine.AI).count(),
				all.stream().filter(AgentStep::isWriteAction).count(),
				all.stream().mapToLong(AgentStep::getDurationMs).sum(), tokens,
				all.stream().anyMatch(AgentStep::isTokensEstimated), roleCounts, run.getLedgerHash(), verified,
				Boolean.TRUE.equals(verified) ? all.size() : 0);
	}

	/** Every step, as JSON: the run header and the whole trail. */
	public Map<String, Object> auditJson(UUID id) {
		AgentRun run = find(id);
		List<AgentStep> all = steps.findByRunIdOrderByOrdinalAsc(id);
		Map<String, Object> export = new LinkedHashMap<>();
		export.put("investigationId", run.getId());
		export.put("repositoryId", run.getRepositoryId());
		export.put("snapshotId", run.getSnapshotId());
		export.put("type", run.getType());
		export.put("status", run.getStatus());
		export.put("partial", run.isPartial());
		export.put("ledgerHash", run.getLedgerHash());
		export.put("chainVerified", AuditHasher.verify(run, all));
		export.put("hashAlgorithm", "SHA-256 over the canonical JSON of each step plus the previous step's hash (a hash chain, not a signature)");
		export.put("steps", all.stream().map(s -> toDto(run, s)).toList());
		return export;
	}

	public String auditCsv(UUID id) {
		AgentRun run = find(id);
		StringBuilder csv = new StringBuilder(
				"ordinal,role,tool,engine,status,writeAction,startedAt,offsetMs,durationMs,inputTokens,outputTokens,inputs,outputText,prevHash,recordHash\n");
		for (AgentStep s : steps.findByRunIdOrderByOrdinalAsc(id)) {
			long offset = run.getStartedAt() == null ? 0 : Duration.between(run.getStartedAt(), s.getStartedAt()).toMillis();
			csv.append(s.getOrdinal()).append(',').append(s.getRole()).append(',').append(cell(s.getToolId())).append(',')
				.append(s.getEngine()).append(',').append(s.getStatus()).append(',').append(s.isWriteAction()).append(',')
				.append(s.getStartedAt()).append(',').append(offset).append(',').append(s.getDurationMs()).append(',')
				.append(s.getInputTokens() == null ? "" : s.getInputTokens()).append(',')
				.append(s.getOutputTokens() == null ? "" : s.getOutputTokens()).append(',').append(cell(s.getInputsJson()))
				.append(',').append(cell(s.getOutputText())).append(',').append(s.getPrevHash()).append(',')
				.append(s.getRecordHash()).append('\n');
		}
		return csv.toString();
	}

	/** Quotes a CSV cell and defuses spreadsheet formulas (repository text can start with = + - @). */
	static String cell(String value) {
		if (value == null) {
			return "";
		}
		String safe = value.replace("\r", " ").replace("\n", " ");
		if (!safe.isEmpty() && "=+-@\t".indexOf(safe.charAt(0)) >= 0) {
			safe = "'" + safe;
		}
		return "\"" + safe.replace("\"", "\"\"") + "\"";
	}

	// ── cancel ───────────────────────────────────────────────────────────────────────────────────

	public InvestigationSummaryDTO cancel(UUID id) {
		AgentRun run = transactions.execute(tx -> {
			AgentRun row = find(id);
			if (row.getStatus().terminal()) {
				throw new ConflictException("The investigation has already ended (" + row.getStatus() + ").");
			}
			row.requestCancel();
			return row;
		});
		return summary(run, snapshotCommit(run.getSnapshotId(), run));
	}

	// ── mapping ──────────────────────────────────────────────────────────────────────────────────

	private AgentRun find(UUID id) {
		return runs.findById(id).orElseThrow(() -> new ResourceNotFoundException("Investigation not found."));
	}

	private String snapshotCommit(UUID snapshotId, AgentRun run) {
		return transactions.execute(tx -> reports.scope(run.getRepositoryId(), snapshotId, run.getAnalysisRunId())
			.snapshot()
			.getCommitSha());
	}

	private InvestigationSummaryDTO summary(AgentRun run, String sha) {
		return new InvestigationSummaryDTO(run.getId(), run.getRepositoryId(), run.getSnapshotId(), sha, run.getType().name(),
				run.getStatus().name(), run.isPartial(), run.getBudgetReason(), run.getFailureReason(), run.getRequestedAt(),
				run.getStartedAt(), run.getCompletedAt(), duration(run), run.getSpecialistCount(), run.getAiCalls(),
				run.getMaxAiCalls(), run.getTokensUsed(), run.isTokensEstimated(), run.getMaxTokens(),
				run.getEstimatedCost(), run.getCurrency());
	}

	private static Long duration(AgentRun run) {
		return run.getStartedAt() == null || run.getCompletedAt() == null ? null
				: Duration.between(run.getStartedAt(), run.getCompletedAt()).toMillis();
	}

	private static AgentStepDTO toDto(AgentRun run, AgentStep s) {
		long offset = run.getStartedAt() == null ? 0 : Duration.between(run.getStartedAt(), s.getStartedAt()).toMillis();
		List<Object> evidence = new ArrayList<>();
		JsonNode evidenceNode = AuditJson.JSON.readTree(s.getEvidenceJson());
		evidenceNode.forEach(n -> evidence.add(AuditJson.JSON.treeToValue(n, Object.class)));
		List<String> warnings = new ArrayList<>();
		AuditJson.JSON.readTree(s.getWarningsJson()).forEach(n -> warnings.add(n.asString()));
		return new AgentStepDTO(s.getId(), s.getOrdinal(), s.getRole().name(), s.getRole().title(), s.getToolId(),
				s.getEngine().name(), s.getStatus().name(), s.isWriteAction(), s.getStartedAt(), offset, s.getDurationMs(),
				AuditJson.JSON.treeToValue(AuditJson.JSON.readTree(s.getInputsJson()), Object.class),
				AuditJson.JSON.treeToValue(AuditJson.JSON.readTree(s.getOutputJson()), Object.class), s.getOutputText(),
				evidence, warnings,
				s.getAiJson() == null ? null : AuditJson.JSON.treeToValue(AuditJson.JSON.readTree(s.getAiJson()), Object.class),
				s.getInputTokens(), s.getOutputTokens(), s.isTokensEstimated(), s.getPrevHash(), s.getRecordHash());
	}

}
