package com.repointelligence.agent.tools;

import com.repointelligence.agent.AgentProperties;
import com.repointelligence.agent.tools.ToolData.ArchitectureData;
import com.repointelligence.agent.tools.ToolData.CollectionRelation;
import com.repointelligence.agent.tools.ToolData.DocsData;
import com.repointelligence.agent.tools.ToolData.ExcerptData;
import com.repointelligence.agent.tools.ToolData.FindingRow;
import com.repointelligence.agent.tools.ToolData.FindingsData;
import com.repointelligence.agent.tools.ToolData.ImpactData;
import com.repointelligence.agent.tools.ToolData.OverviewData;
import com.repointelligence.agent.tools.ToolData.ScopeData;
import com.repointelligence.agent.tools.ToolData.SearchData;
import com.repointelligence.agent.tools.ToolData.SearchHit;
import com.repointelligence.agent.tools.ToolData.SectionRow;
import com.repointelligence.agent.tools.ToolData.TestsData;
import com.repointelligence.agent.tools.ToolData.VulnerabilityData;
import com.repointelligence.agent.tools.ToolData.VulnerableDependency;
import com.repointelligence.ai.provider.AIProperties;
import com.repointelligence.analysis.domain.CoverageScope;
import com.repointelligence.analysis.domain.VulnerabilityStatus;
import com.repointelligence.architecture.api.ArchitectureReportDTO;
import com.repointelligence.architecture.application.ArchitectureReportService;
import com.repointelligence.architecture.domain.EntityRelationshipType;
import com.repointelligence.common.model.AnalysisCategory;
import com.repointelligence.common.model.Severity;
import com.repointelligence.common.security.SecretRedactor;
import com.repointelligence.impact.api.ImpactAnalysisDTO;
import com.repointelligence.impact.api.ImpactAnalysisRequestDTO;
import com.repointelligence.impact.api.SymbolPickerDTO;
import com.repointelligence.impact.application.ImpactAnalysisService;
import com.repointelligence.rag.api.SearchResponseDTO;
import com.repointelligence.rag.retrieval.ChunkFilter;
import com.repointelligence.rag.retrieval.SearchService;
import com.repointelligence.report.api.ConsolidatedReportDTO;
import com.repointelligence.report.api.CoverageRecordDTO;
import com.repointelligence.report.api.CoverageReportDTO;
import com.repointelligence.report.api.DependencyDTO;
import com.repointelligence.report.api.FindingDTO;
import com.repointelligence.report.api.ReportSectionDTO;
import com.repointelligence.report.api.TestsReportDTO;
import com.repointelligence.report.application.ReportService;
import com.repointelligence.repository.api.PageResponse;
import com.repointelligence.repository.application.SnapshotSourceService;
import com.repointelligence.repository.domain.FileRecord;
import com.repointelligence.repository.domain.FileType;
import com.repointelligence.repository.infrastructure.persistence.FileRecordRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Component;

/**
 * The read-only tools of an investigation, one small class each. They call the services that already serve the
 * report, architecture, impact and search endpoints: nothing here writes, and nothing here reaches outside the
 * {@link ToolContext}'s snapshot.
 */
public final class ReadTools {

	/** Repository-relative path: a conservative character set (the {@link #safePath} check adds the rest). */
	public static final String PATH = "(?!.*\\.\\.)(?!.*//)(?!/)[A-Za-z0-9_.@+\\-/]{1,300}";

	static final String CATEGORY = "ARCHITECTURE|CODE_QUALITY|SECURITY|TESTS|STRUCTURE|DEPENDENCIES";

	private ReadTools() {
	}

	/** True for a path that stays inside the repository: relative, no {@code ..}, no empty segments. */
	static boolean safePath(String path) {
		return path != null && !path.startsWith("/") && !path.contains("..") && !path.contains("//")
				&& path.matches(PATH);
	}

	static List<EvidenceRef> refs(List<FindingRow> rows, int max) {
		List<EvidenceRef> refs = new ArrayList<>();
		for (FindingRow row : rows) {
			if (refs.size() >= max) {
				break;
			}
			refs.add(new EvidenceRef("FINDING", row.title(), row.filePath(), row.startLine(), row.endLine(),
					row.sourceUrl()));
		}
		return refs;
	}

	static FindingRow row(FindingDTO f) {
		return new FindingRow(String.valueOf(f.id()), f.severity(), f.confidence(), f.category(), f.title(), f.ruleId(),
				f.analyzerId(), f.filePath(), f.startLine(), f.endLine(), f.module(), f.fingerprint(),
				f.suggestedNextStep(), f.sourceUrl(), evidenceText(f.evidence()));
	}

	/** A bounded, secret-redacted one-line rendering of the analyzer's own evidence map. */
	static String evidenceText(Map<String, Object> evidence) {
		if (evidence == null || evidence.isEmpty()) {
			return null;
		}
		StringBuilder text = new StringBuilder();
		for (Map.Entry<String, Object> entry : new TreeMap<>(evidence).entrySet()) {
			if (text.length() > 0) {
				text.append("; ");
			}
			text.append(entry.getKey()).append('=').append(entry.getValue());
			if (text.length() > 300) {
				break;
			}
		}
		String redacted = SecretRedactor.redact(text.toString());
		return redacted.length() > 300 ? redacted.substring(0, 300) + "..." : redacted;
	}

	static Map<String, Long> severityCounts(ReportSectionDTO section) {
		Map<String, Long> counts = new LinkedHashMap<>();
		for (Severity severity : Severity.values()) {
			counts.put(severity.name(), section.findingCountsBySeverity().getOrDefault(severity, 0L));
		}
		return counts;
	}

	/** Shared reading of findings through the report service. */
	static FindingsData readFindings(ReportService reports, ToolContext context, AnalysisCategory category, int max) {
		ConsolidatedReportDTO report = context.report().get();
		ReportSectionDTO section = report.sections().stream().filter(s -> s.category() == category).findFirst().orElse(null);
		boolean analyzed = section != null && section.findingCountsBySeverity() != null;
		String status = section == null ? "NOT_ANALYZED" : section.status().name();
		String sectionSummary = section == null ? "Not analyzed." : section.summary();
		if (!analyzed) {
			return new FindingsData(category, false, status, sectionSummary, null, null, List.of(), false);
		}
		List<FindingRow> rows = new ArrayList<>();
		long total = 0;
		int page = 0;
		while (rows.size() < max) {
			PageResponse<FindingDTO> result = reports.findings(context.repositoryId(), context.snapshotId(), category, null,
					null, null, null, null, "severity", page, 100);
			total = result.totalElements();
			for (FindingDTO f : result.items()) {
				if (rows.size() < max) {
					rows.add(row(f));
				}
			}
			if (result.items().isEmpty() || page + 1 >= result.totalPages()) {
				break;
			}
			page++;
		}
		return new FindingsData(category, true, status, sectionSummary, total, severityCounts(section), rows,
				total > rows.size());
	}

	/** The audit copy of a findings result: the first 60 rows without the long evidence text (the report keeps the rest). */
	static FindingsData audit(FindingsData data) {
		List<FindingRow> rows = data.rows()
			.stream()
			.limit(60)
			.map(r -> new FindingRow(r.id(), r.severity(), r.confidence(), r.category(), r.title(), r.ruleId(), r.analyzerId(),
					r.filePath(), r.startLine(), r.endLine(), r.module(), r.fingerprint(), null, null, null))
			.toList();
		return new FindingsData(data.category(), data.analyzed(), data.sectionStatus(), data.sectionSummary(), data.total(),
				data.countsBySeverity(), rows, data.truncated() || data.rows().size() > rows.size());
	}

	// ── scope.confirm ────────────────────────────────────────────────────────────────────────────

	@Component
	public static class ScopeTool implements AgentTool {

		private final ReportService reports;

		public ScopeTool(ReportService reports) {
			this.reports = reports;
		}

		@Override
		public String id() {
			return "scope.confirm";
		}

		@Override
		public String description() {
			return "Confirms that the snapshot belongs to the repository and that the pinned analysis run is still its latest completed run.";
		}

		@Override
		public Map<String, ArgumentRule> arguments() {
			return Map.of();
		}

		@Override
		public ToolOutcome execute(ToolContext context, Map<String, String> arguments) {
			ReportService.ReportScope scope = reports.scope(context.repositoryId(), context.snapshotId(), null);
			boolean latest = scope.run().getId().equals(context.analysisRunId());
			ScopeData data = new ScopeData(context.owner(), context.repo(), context.commitSha(),
					context.analysisRunId().toString(), latest);
			ToolOutcome outcome = ToolOutcome.of(data,
					context.owner() + "/" + context.repo() + " at " + context.commitSha().substring(0, 7)
							+ (latest ? ": analysis run confirmed." : ": a newer analysis run exists."),
					List.of(EvidenceRef.fact("SCOPE", context.owner() + "/" + context.repo() + "@" + context.commitSha())));
			return latest ? outcome
					: outcome.withWarnings(List.of(
							"The snapshot was analysed again after this investigation started; the stored results may now come from a newer run."));
		}

	}

	// ── report.overview ──────────────────────────────────────────────────────────────────────────

	@Component
	public static class OverviewTool implements AgentTool {

		@Override
		public String id() {
			return "report.overview";
		}

		@Override
		public String description() {
			return "Technologies, modules, entry points, per-category analysis status and the recorded limitations of the pinned analysis run.";
		}

		@Override
		public Map<String, ArgumentRule> arguments() {
			return Map.of();
		}

		@Override
		@SuppressWarnings("unchecked")
		public ToolOutcome execute(ToolContext context, Map<String, String> arguments) {
			ConsolidatedReportDTO report = context.report().get();
			List<String> technologies = report.technologies()
				.stream()
				.map(t -> t.name() + (t.version() == null ? "" : " " + t.version()) + " (" + t.kind() + ", "
						+ t.confidence() + ")")
				.toList();
			List<String> modules = report.structure()
				.modules()
				.stream()
				.map(m -> m.path() + " [" + m.name() + "]")
				.toList();
			List<SectionRow> sections = report.sections()
				.stream()
				.map(s -> new SectionRow(s.category().name(), s.status().name(),
						s.findingCountsBySeverity() == null ? null : severityCounts(s), s.summary()))
				.toList();
			List<String> limitations = report.limitations()
				.stream()
				.map(l -> (l.analyzerId() == null ? "" : l.analyzerId() + ": ") + l.reason())
				.toList();
			Map<String, Object> summary = report.structure().summary();
			Integer totalFiles = summary != null && summary.get("totalFiles") instanceof Number n ? n.intValue() : null;
			Map<String, Object> filesByType = summary != null && summary.get("filesByType") instanceof Map<?, ?> m
					? (Map<String, Object>) m : Map.of();
			OverviewData data = new OverviewData(technologies, modules.size(), modules, report.structure().entryPoints(),
					sections, limitations, report.dependencyCount(), totalFiles, filesByType);
			return ToolOutcome.of(data,
					technologies.size() + " technologies, " + modules.size() + " modules, " + limitations.size()
							+ " limitations.",
					List.of(EvidenceRef.fact("REPORT", "Consolidated report of run " + context.analysisRunId())));
		}

	}

	// ── findings.list / findings.for-file ───────────────────────────────────────────────────────

	@Component
	public static class FindingsTool implements AgentTool {

		private final ReportService reports;

		private final AgentProperties properties;

		public FindingsTool(ReportService reports, AgentProperties properties) {
			this.reports = reports;
			this.properties = properties;
		}

		@Override
		public String id() {
			return "findings.list";
		}

		@Override
		public String description() {
			return "Stored findings of one category of the pinned run, most severe first, with their counts by severity.";
		}

		@Override
		public Map<String, ArgumentRule> arguments() {
			return Map.of("category", ArgumentRule.required(CATEGORY), "maxItems", ArgumentRule.optional("[0-9]{1,3}"));
		}

		@Override
		public ToolOutcome execute(ToolContext context, Map<String, String> arguments) {
			AnalysisCategory category = AnalysisCategory.valueOf(arguments.get("category"));
			int max = Math.min(properties.maxFindingsPerCategory(),
					arguments.containsKey("maxItems") ? Math.max(1, Integer.parseInt(arguments.get("maxItems")))
							: properties.maxFindingsPerCategory());
			FindingsData data = readFindings(reports, context, category, max);
			String summary = !data.analyzed() ? category + " was not analyzed (" + data.sectionStatus() + ")."
					: data.rows().size() + " of " + data.total() + " " + category + " findings read.";
			ToolOutcome outcome = ToolOutcome.of(data, audit(data), summary, refs(data.rows(), 20));
			return data.truncated()
					? outcome.withWarnings(List.of("Only the " + data.rows().size() + " most severe of " + data.total() + " "
							+ category + " findings were read (agent.max-findings-per-category)."))
					: outcome;
		}

	}

	@Component
	public static class FindingsForFileTool implements AgentTool {

		private final ReportService reports;

		public FindingsForFileTool(ReportService reports) {
			this.reports = reports;
		}

		@Override
		public String id() {
			return "findings.for-file";
		}

		@Override
		public String description() {
			return "Stored findings of every category for one file or folder of the snapshot.";
		}

		@Override
		public Map<String, ArgumentRule> arguments() {
			return Map.of("filePath", ArgumentRule.required(PATH));
		}

		@Override
		public ToolOutcome execute(ToolContext context, Map<String, String> arguments) {
			String file = arguments.get("filePath");
			if (!safePath(file)) {
				throw new ToolRejectedException("filePath must be a repository-relative path.");
			}
			PageResponse<FindingDTO> page = reports.findings(context.repositoryId(), context.snapshotId(), null, null, null,
					file, null, null, "severity", 0, 30);
			List<FindingRow> rows = page.items().stream().map(ReadTools::row).toList();
			FindingsData data = new FindingsData(null, true, "COMPLETED", "Findings of " + file, page.totalElements(),
					null, rows, page.totalElements() > rows.size());
			return ToolOutcome.of(data, rows.size() + " of " + page.totalElements() + " findings in " + file + ".",
					refs(rows, 10));
		}

	}

	// ── dependencies.vulnerable ─────────────────────────────────────────────────────────────────

	@Component
	public static class VulnerabilityTool implements AgentTool {

		private static final int PAGE = 500;

		private static final int MAX_PAGES = 6;

		private final ReportService reports;

		public VulnerabilityTool(ReportService reports) {
			this.reports = reports;
		}

		@Override
		public String id() {
			return "dependencies.vulnerable";
		}

		@Override
		public String description() {
			return "Dependency inventory counted by known-vulnerability status of the pinned run (NOT_CHECKED never means safe).";
		}

		@Override
		public Map<String, ArgumentRule> arguments() {
			return Map.of();
		}

		@Override
		public ToolOutcome execute(ToolContext context, Map<String, String> arguments) {
			if (context.report().get().dependencyCount() == null) {
				return ToolOutcome.of(new VulnerabilityData(false, 0, 0, 0, 0, List.of()),
						"No dependency analyzer completed: dependencies and vulnerabilities were not checked.",
						List.of(EvidenceRef.fact("DEPENDENCIES", "not analyzed")));
			}
			long total = 0;
			long vulnerable = 0;
			long notChecked = 0;
			long notCheckable = 0;
			boolean looked = false;
			List<VulnerableDependency> items = new ArrayList<>();
			for (int page = 0; page < MAX_PAGES; page++) {
				PageResponse<DependencyDTO> result = reports.dependencies(context.repositoryId(), context.snapshotId(), null,
						null, null, null, page, PAGE);
				for (DependencyDTO d : result.items()) {
					total++;
					VulnerabilityStatus status = d.vulnerabilityStatus();
					if (status == VulnerabilityStatus.VULNERABLE) {
						vulnerable++;
						looked = true;
						if (items.size() < 20) {
							items.add(new VulnerableDependency(
									(d.namespace() == null ? "" : d.namespace() + ":") + d.name(),
									d.resolvedVersion() != null ? d.resolvedVersion() : d.declaredVersion(),
									d.vulnerabilityIds() == null ? List.of() : d.vulnerabilityIds(), d.manifestPath()));
						}
					}
					else if (status == VulnerabilityStatus.NO_KNOWN_VULNERABILITIES) {
						looked = true;
					}
					else if (status == VulnerabilityStatus.NOT_CHECKABLE) {
						notCheckable++;
					}
					else {
						notChecked++;
					}
				}
				if (page + 1 >= result.totalPages()) {
					break;
				}
			}
			VulnerabilityData data = new VulnerabilityData(looked, total, vulnerable, notChecked, notCheckable, items);
			String summary = looked ? vulnerable + " of " + total + " dependencies have known vulnerabilities."
					: "Dependencies were not looked up for known vulnerabilities (the lookup is off or unavailable).";
			return ToolOutcome.of(data, summary, List.of(EvidenceRef.fact("DEPENDENCIES", total + " dependencies")));
		}

	}

	// ── architecture.report ─────────────────────────────────────────────────────────────────────

	@Component
	public static class ArchitectureTool implements AgentTool {

		private final ArchitectureReportService architecture;

		public ArchitectureTool(ArchitectureReportService architecture) {
			this.architecture = architecture;
		}

		@Override
		public String id() {
			return "architecture.report";
		}

		@Override
		public String description() {
			return "Architecture facts of the pinned run: layers, endpoints, entity relationships, cycles and limitations.";
		}

		@Override
		public Map<String, ArgumentRule> arguments() {
			return Map.of();
		}

		@Override
		public ToolOutcome execute(ToolContext context, Map<String, String> arguments) {
			ArchitectureReportDTO report = architecture.report(context.repositoryId(), context.snapshotId(),
					context.analysisRunId());
			List<String> endpointFiles = report.endpoints()
				.stream()
				.map(ArchitectureReportDTO.EndpointDTO::filePath)
				.filter(p -> p != null)
				.distinct()
				.sorted()
				.toList();
			List<CollectionRelation> relations = new ArrayList<>();
			for (ArchitectureReportDTO.EntityDTO entity : report.entities()) {
				for (ArchitectureReportDTO.EntityRelationDTO relation : entity.relationships()) {
					if (relation.type() == EntityRelationshipType.ONE_TO_MANY
							|| relation.type() == EntityRelationshipType.MANY_TO_MANY) {
						relations.add(new CollectionRelation(entity.name(), relation.field(), relation.type().name(),
								relation.target(), entity.filePath(), entity.line(), entity.sourceUrl()));
					}
				}
			}
			ArchitectureData data = new ArchitectureData(report.supported(), report.status().name(), report.unsupported(),
					report.summary(), report.cycles().size(), endpointFiles, relations, report.limitations());
			String summary = report.supported() ? report.layers().size() + " layers, " + report.endpoints().size()
					+ " endpoints, " + report.entities().size() + " entities, " + report.cycles().size() + " cycles."
					: "No architecture analyzer applies to this repository.";
			return ToolOutcome.of(data, summary,
					List.of(EvidenceRef.fact("ARCHITECTURE", "Architecture report of run " + context.analysisRunId())));
		}

	}

	// ── tests.report ────────────────────────────────────────────────────────────────────────────

	@Component
	public static class TestsTool implements AgentTool {

		private final ReportService reports;

		public TestsTool(ReportService reports) {
			this.reports = reports;
		}

		@Override
		public String id() {
			return "tests.report";
		}

		@Override
		public String description() {
			return "Test inventory and committed coverage report of the pinned run (coverage is never estimated).";
		}

		@Override
		public Map<String, ArgumentRule> arguments() {
			return Map.of();
		}

		@Override
		public ToolOutcome execute(ToolContext context, Map<String, String> arguments) {
			TestsReportDTO tests = reports.tests(context.repositoryId(), context.snapshotId());
			CoverageReportDTO coverage = reports.coverage(context.repositoryId(), context.snapshotId());
			boolean available = coverage.records() != null && !coverage.records().isEmpty();
			Double percent = null;
			if (available) {
				long covered = 0;
				long missed = 0;
				for (CoverageRecordDTO r : coverage.records()) {
					if (r.scope() == CoverageScope.BUNDLE && r.lineCovered() != null && r.lineMissed() != null) {
						covered += r.lineCovered();
						missed += r.lineMissed();
					}
				}
				percent = covered + missed == 0 ? null : Math.round(1000.0 * covered / (covered + missed)) / 10.0;
			}
			List<String> untested = tests.untestedClasses().stream().limit(200).toList();
			TestsData data = new TestsData(tests.testClasses(), tests.testMethods(), tests.untestedClasses().size(), untested,
					available, coverage.message(), percent);
			return ToolOutcome.of(data,
					(tests.testClasses() == null ? "Tests were not counted" : tests.testClasses() + " test classes") + "; "
							+ tests.untestedClasses().size() + " classes without a test by naming convention; "
							+ (percent == null ? "coverage not available." : "line coverage " + percent + "%."),
					List.of(EvidenceRef.fact("TESTS", "Test inventory of run " + context.analysisRunId())));
		}

	}

	// ── impact.analyze ──────────────────────────────────────────────────────────────────────────

	@Component
	public static class ImpactTool implements AgentTool {

		private final ImpactAnalysisService impact;

		public ImpactTool(ImpactAnalysisService impact) {
			this.impact = impact;
		}

		@Override
		public String id() {
			return "impact.analyze";
		}

		@Override
		public String description() {
			return "Change impact of the main type declared in one file, from the stored dependency graph (no model).";
		}

		@Override
		public Map<String, ArgumentRule> arguments() {
			return Map.of("filePath", ArgumentRule.required(PATH));
		}

		@Override
		public ToolOutcome execute(ToolContext context, Map<String, String> arguments) {
			String file = arguments.get("filePath");
			if (!safePath(file)) {
				throw new ToolRejectedException("filePath must be a repository-relative path.");
			}
			String name = file.substring(file.lastIndexOf('/') + 1);
			int dot = name.lastIndexOf('.');
			String simple = dot > 0 ? name.substring(0, dot) : name;
			SymbolPickerDTO picked = impact.symbols(context.repositoryId(), context.snapshotId(), simple, 25);
			if (!"OK".equals(picked.status())) {
				return unresolved(file, picked.reason());
			}
			SymbolPickerDTO.PickerSymbol symbol = picked.symbols()
				.stream()
				.filter(s -> file.equals(s.filePath()))
				.filter(s -> List.of("CLASS", "INTERFACE", "ENUM", "RECORD").contains(s.kind()))
				.findFirst()
				.orElse(null);
			if (symbol == null) {
				return unresolved(file,
						"No class, interface, enum or record declared in " + file + " was found in the symbol graph.");
			}
			ImpactAnalysisDTO result = impact.analyze(context.repositoryId(), context.snapshotId(),
					new ImpactAnalysisRequestDTO(symbol.id(), null, null, false, null));
			if (!"OK".equals(result.status())) {
				return unresolved(file, result.reason());
			}
			List<String> top = result.components()
				.stream()
				.limit(8)
				.map(c -> c.name() + " (depth " + c.depth() + ", " + c.confidence() + ")")
				.toList();
			ImpactData data = new ImpactData(true, null, result.target().qualifiedName(), file, result.target().startLine(),
					result.risk() == null ? null : result.risk().level(),
					result.risk() == null ? null : result.risk().score(),
					result.risk() == null ? null : result.risk().maxScore(), result.components().size(),
					result.endpoints().size(), result.tests().size(), result.modules().size(), top, result.limitations(),
					result.truncated(), result.target().sourceUrl());
			return ToolOutcome.of(data,
					result.target().name() + ": " + result.components().size() + " affected components, "
							+ result.endpoints().size() + " endpoints, " + result.tests().size() + " tests"
							+ (result.risk() == null ? "." : ", heuristic risk " + result.risk().level() + "."),
					List.of(EvidenceRef.file("IMPACT", "Impact of " + result.target().qualifiedName(), file,
							result.target().startLine(), result.target().sourceUrl())));
		}

		private static ToolOutcome unresolved(String file, String reason) {
			return ToolOutcome
				.of(new ImpactData(false, reason, null, file, null, null, null, null, 0, 0, 0, 0, List.of(), List.of(),
						false, null), "Impact analysis was not possible for " + file + ": " + reason, List.of())
				.withWarnings(List.of(reason == null ? "Impact analysis was not possible." : reason));
		}

	}

	// ── search.symbol ───────────────────────────────────────────────────────────────────────────

	@Component
	public static class SearchTool implements AgentTool {

		private final SearchService search;

		public SearchTool(SearchService search) {
			this.search = search;
		}

		@Override
		public String id() {
			return "search.symbol";
		}

		@Override
		public String description() {
			return "Exact lookup of a class or method name in the snapshot's symbol graph (no model).";
		}

		@Override
		public Map<String, ArgumentRule> arguments() {
			return Map.of("query",
					ArgumentRule.required("[A-Za-z_$][A-Za-z0-9_$]{0,80}([.#][A-Za-z_$][A-Za-z0-9_$]{0,80}){0,4}"));
		}

		@Override
		public ToolOutcome execute(ToolContext context, Map<String, String> arguments) {
			String query = arguments.get("query");
			SearchResponseDTO response = search.search(context.repositoryId(), context.snapshotId(), query, "symbol",
					new ChunkFilter(null, null, null), 5);
			List<SearchHit> hits = response.results()
				.stream()
				.map(r -> new SearchHit(r.name(), r.qualifiedName(), r.filePath(), r.startLine(), r.sourceUrl()))
				.toList();
			SearchData data = new SearchData(query, response.status(), response.reason(), hits);
			List<EvidenceRef> refs = hits.stream()
				.map(h -> EvidenceRef.file("SEARCH", h.qualifiedName() == null ? h.name() : h.qualifiedName(), h.filePath(),
						h.line(), h.sourceUrl()))
				.toList();
			return ToolOutcome.of(data, hits.size() + " symbol hits for " + query + ".", refs);
		}

	}

	// ── files.docs ──────────────────────────────────────────────────────────────────────────────

	@Component
	public static class DocsTool implements AgentTool {

		private final FileRecordRepository files;

		public DocsTool(FileRecordRepository files) {
			this.files = files;
		}

		@Override
		public String id() {
			return "files.docs";
		}

		@Override
		public String description() {
			return "Documentation files recorded for the snapshot (names only; no content is read).";
		}

		@Override
		public Map<String, ArgumentRule> arguments() {
			return Map.of();
		}

		@Override
		public ToolOutcome execute(ToolContext context, Map<String, String> arguments) {
			List<String> docs = files.findBySnapshotId(context.snapshotId())
				.stream()
				.filter(f -> f.getFileType() == FileType.DOCS)
				.map(FileRecord::getPath)
				.sorted()
				.toList();
			boolean readme = docs.stream().anyMatch(p -> base(p).startsWith("readme"));
			boolean contributing = docs.stream().anyMatch(p -> base(p).startsWith("contributing"));
			boolean changelog = docs.stream().anyMatch(p -> base(p).startsWith("changelog") || base(p).startsWith("changes"));
			DocsData data = new DocsData(docs.size(), readme, contributing, changelog, docs.stream().limit(10).toList());
			return ToolOutcome.of(data, docs.size() + " documentation files" + (readme ? ", README present." : ", no README."),
					List.of(EvidenceRef.fact("FILES", docs.size() + " documentation files")));
		}

		private static String base(String path) {
			return path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
		}

	}

	// ── source.excerpt ──────────────────────────────────────────────────────────────────────────

	@Component
	public static class ExcerptTool implements AgentTool {

		private final SnapshotSourceService sources;

		private final AIProperties aiProperties;

		private final AgentProperties properties;

		public ExcerptTool(SnapshotSourceService sources, AIProperties aiProperties, AgentProperties properties) {
			this.sources = sources;
			this.aiProperties = aiProperties;
			this.properties = properties;
		}

		@Override
		public String id() {
			return "source.excerpt";
		}

		@Override
		public String description() {
			return "A bounded range of lines of one source file at the snapshot's commit, read as text (never executed).";
		}

		@Override
		public Map<String, ArgumentRule> arguments() {
			return Map.of("filePath", ArgumentRule.required(PATH), "startLine", ArgumentRule.required("[0-9]{1,6}"),
					"endLine", ArgumentRule.required("[0-9]{1,6}"));
		}

		@Override
		public ToolOutcome execute(ToolContext context, Map<String, String> arguments) {
			String file = arguments.get("filePath");
			if (!safePath(file)) {
				throw new ToolRejectedException("filePath must be a repository-relative path.");
			}
			int start = Math.max(1, Integer.parseInt(arguments.get("startLine")));
			int end = Math.min(Integer.parseInt(arguments.get("endLine")), start + properties.excerptLines() - 1);
			SnapshotSourceService.Excerpt excerpt = sources.read(context.snapshotId(), file, start, end,
					aiProperties.source().allowDownload());
			ExcerptData data = new ExcerptData(file, excerpt.startLine(), excerpt.endLine(), excerpt.available(),
					excerpt.unavailableReason(), excerpt.text());
			// the audit trail records where the excerpt came from, never the source text
			ExcerptData audit = new ExcerptData(file, excerpt.startLine(), excerpt.endLine(), excerpt.available(),
					excerpt.unavailableReason(), null);
			String summary = excerpt.available() ? file + " lines " + excerpt.startLine() + "-" + excerpt.endLine() + " read."
					: file + " could not be read: " + excerpt.unavailableReason() + ".";
			List<EvidenceRef> refs = excerpt.available()
					? List.of(new EvidenceRef("SOURCE", file, file, excerpt.startLine(), excerpt.endLine(), null))
					: List.of();
			ToolOutcome outcome = ToolOutcome.of(data, audit, summary, refs);
			return excerpt.available() ? outcome : outcome.withWarnings(List.of(summary));
		}

	}

}
