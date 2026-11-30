package com.repointelligence.agent.application;

import com.repointelligence.agent.AgentProperties;
import com.repointelligence.agent.api.InvestigationReportDTO.SpecialistItem;
import com.repointelligence.agent.domain.SpecialistRole;
import com.repointelligence.agent.tools.ToolData.ArchitectureData;
import com.repointelligence.agent.tools.ToolData.CollectionRelation;
import com.repointelligence.agent.tools.ToolData.DocsData;
import com.repointelligence.agent.tools.ToolData.FindingRow;
import com.repointelligence.agent.tools.ToolData.FindingsData;
import com.repointelligence.agent.tools.ToolData.ImpactData;
import com.repointelligence.agent.tools.ToolData.OverviewData;
import com.repointelligence.agent.tools.ToolData.TestsData;
import com.repointelligence.agent.tools.ToolData.VulnerabilityData;
import com.repointelligence.agent.tools.ToolOutcome;
import com.repointelligence.common.model.AnalysisCategory;
import com.repointelligence.common.model.Confidence;
import com.repointelligence.common.model.Severity;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * The deterministic work of each specialist role: which allowlisted tools it calls, how it turns their results
 * into items and rankable signals, and its status. A role is a method here plus its tool allowlist in
 * {@code AgentToolRegistry}; to add one, add both and the role to {@code InvestigationType}.
 *
 * <p>Status rule (the same for every specialist): <b>UNAVAILABLE</b> when the data it needs was not analyzed or its
 * tool failed (never "0 issues"); <b>ISSUES</b> when at least one item has severity MEDIUM or higher;
 * <b>ATTENTION</b> when there are only LOW or INFO items, or the analysis behind it was incomplete;
 * <b>PASS</b> when it was analyzed and found nothing.
 */
@Component
class SpecialistWorkflows {

	/** Rules whose findings hint at runtime cost (resource handling, complexity hotspots). */
	private static final Set<String> PERFORMANCE_RULES = Set.of("closeresource", "cyclomaticcomplexity",
			"cognitivecomplexity", "ncsscount", "godclass");

	private final AgentSteps steps;

	private final RiskCorrelator correlator;

	private final AgentProperties properties;

	SpecialistWorkflows(AgentSteps steps, RiskCorrelator correlator, AgentProperties properties) {
		this.steps = steps;
		this.correlator = correlator;
		this.properties = properties;
	}

	SpecialistResult investigate(RunContext ctx, SpecialistRole role, List<SpecialistResult> soFar) {
		return switch (role) {
			case REPOSITORY -> repository(ctx);
			case ARCHITECTURE -> architecture(ctx);
			case CODE_QUALITY -> findingsBased(ctx, role, AnalysisCategory.CODE_QUALITY, null);
			case SECURITY -> security(ctx);
			case PERFORMANCE -> performance(ctx);
			case IMPACT -> impact(ctx, soFar);
			case TEST -> tests(ctx);
			case DOCUMENTATION -> documentation(ctx);
			case ORCHESTRATOR -> throw new IllegalArgumentException("The orchestrator is not a specialist.");
		};
	}

	// ── 1 repository ─────────────────────────────────────────────────────────────────────────────

	private SpecialistResult repository(RunContext ctx) {
		ToolOutcome outcome = steps.tool(ctx, SpecialistRole.REPOSITORY, "report.overview", Map.of());
		if (outcome == null) {
			return SpecialistResult.unavailable(SpecialistRole.REPOSITORY, "The overview tool failed; see the audit trail.");
		}
		OverviewData data = (OverviewData) outcome.data();
		SpecialistResult result = new SpecialistResult(SpecialistRole.REPOSITORY);
		result.summary = data.technologies().size() + " technologies, " + data.moduleCount() + " modules, "
				+ (data.totalFiles() == null ? "an unknown number of" : data.totalFiles()) + " files; "
				+ data.limitations().size() + " recorded analysis limitations.";
		result.facts.add("Technologies: " + String.join(", ", data.technologies().stream().limit(8).toList()));
		result.facts.add("Modules: " + String.join(", ", data.modules().stream().limit(8).toList()));
		for (String limitation : data.limitations()) {
			result.items.add(new SpecialistItem("Analysis limitation", limitation, null, null, null, null, null, null));
		}
		result.degraded = !data.limitations().isEmpty();
		result.limitations.addAll(data.limitations().stream().limit(10).toList());
		result.issueCount = 0;
		result.status = result.degraded ? "ATTENTION" : "PASS";
		return result;
	}

	// ── 2 architecture ───────────────────────────────────────────────────────────────────────────

	private SpecialistResult architecture(RunContext ctx) {
		SpecialistRole role = SpecialistRole.ARCHITECTURE;
		ToolOutcome archOutcome = steps.tool(ctx, role, "architecture.report", Map.of());
		if (archOutcome != null) {
			ctx.facts.architecture = (ArchitectureData) archOutcome.data();
		}
		FindingsData findings = findings(ctx, role, AnalysisCategory.ARCHITECTURE);
		ArchitectureData arch = ctx.facts.architecture;
		if (findings == null && arch == null) {
			return SpecialistResult.unavailable(role, "Architecture tools failed; see the audit trail.");
		}
		if ((findings == null || !findings.analyzed()) && (arch == null || !arch.supported())) {
			String why = arch != null && !arch.unsupported().isEmpty() ? String.join("; ", arch.unsupported())
					: "No architecture analyzer applies to the technologies of this repository.";
			return SpecialistResult.unavailable(role, "Architecture was not analyzed: " + why);
		}
		SpecialistResult result = fromFindings(role, findings);
		if (arch != null && arch.supported()) {
			result.facts.add("Architecture summary counts: " + arch.summary() + "; cycles: " + arch.cycles());
			arch.limitations().stream().limit(6).forEach(result.boundaries::add);
		}
		return finish(result, "architecture", arch != null && arch.supported() && !"COMPLETED".equals(arch.status()));
	}

	// ── 3 code quality / generic findings ────────────────────────────────────────────────────────

	private SpecialistResult findingsBased(RunContext ctx, SpecialistRole role, AnalysisCategory category,
			java.util.function.Predicate<FindingRow> filter) {
		FindingsData findings = findings(ctx, role, category);
		if (findings == null) {
			return SpecialistResult.unavailable(role, category + " findings could not be read; see the audit trail.");
		}
		if (!findings.analyzed()) {
			return SpecialistResult.unavailable(role,
					category.name().toLowerCase(Locale.ROOT).replace('_', ' ') + " was not analyzed: " + findings.sectionSummary());
		}
		SpecialistResult result = fromFindings(role, findings);
		return finish(result, category.name().toLowerCase(Locale.ROOT).replace('_', ' '),
				"COMPLETED_WITH_WARNINGS".equals(findings.sectionStatus()));
	}

	// ── 4 security ───────────────────────────────────────────────────────────────────────────────

	private SpecialistResult security(RunContext ctx) {
		SpecialistRole role = SpecialistRole.SECURITY;
		FindingsData findings = findings(ctx, role, AnalysisCategory.SECURITY);
		ToolOutcome vulnOutcome = steps.tool(ctx, role, "dependencies.vulnerable", Map.of());
		VulnerabilityData vulnerabilities = vulnOutcome == null ? null : (VulnerabilityData) vulnOutcome.data();
		ctx.facts.vulnerabilities = vulnerabilities;
		if (findings == null) {
			return SpecialistResult.unavailable(role, "Security findings could not be read; see the audit trail.");
		}
		if (!findings.analyzed()) {
			return SpecialistResult.unavailable(role, "Security was not analyzed: " + findings.sectionSummary());
		}
		SpecialistResult result = fromFindings(role, findings);
		if (vulnerabilities != null && vulnerabilities.checked()) {
			result.facts.add("Dependencies with known vulnerabilities: " + vulnerabilities.vulnerable() + " of "
					+ vulnerabilities.total());
		}
		else {
			result.limitations.add(
					"Known vulnerabilities of dependencies were not looked up (lookup off or dependencies not analyzed): dependencies are not reported as safe.");
		}
		return finish(result, "security", "COMPLETED_WITH_WARNINGS".equals(findings.sectionStatus()));
	}

	// ── 5 performance ────────────────────────────────────────────────────────────────────────────

	private SpecialistResult performance(RunContext ctx) {
		SpecialistRole role = SpecialistRole.PERFORMANCE;
		FindingsData quality = findings(ctx, role, AnalysisCategory.CODE_QUALITY);
		ToolOutcome archOutcome = ctx.facts.architecture == null ? steps.tool(ctx, role, "architecture.report", Map.of())
				: null;
		if (archOutcome != null) {
			ctx.facts.architecture = (ArchitectureData) archOutcome.data();
		}
		ArchitectureData arch = ctx.facts.architecture;
		boolean haveQuality = quality != null && quality.analyzed();
		boolean haveArch = arch != null && arch.supported();
		if (!haveQuality && !haveArch) {
			return SpecialistResult.unavailable(role,
					"No performance signals are available: neither code quality nor architecture was analyzed.");
		}
		SpecialistResult result = new SpecialistResult(role);
		if (haveQuality) {
			List<FindingRow> rows = quality.rows()
				.stream()
				.filter(r -> r.ruleId() != null && PERFORMANCE_RULES.contains(r.ruleId().toLowerCase(Locale.ROOT)
						.replaceAll("^.*[./]", "")))
				.toList();
			addRows(result, role, rows);
		}
		if (haveArch) {
			int count = 0;
			for (CollectionRelation relation : arch.collectionRelations()) {
				if (count++ >= 10) {
					break;
				}
				String title = "Collection relationship " + relation.entity() + "." + relation.field() + " (" + relation.type() + ")";
				String detail = "Loading " + relation.entity() + " may load many " + relation.target()
						+ " rows depending on the fetch strategy. This is a structural signal; whether it costs anything at runtime is not determined here.";
				result.items.add(new SpecialistItem(title, detail, Severity.LOW, Confidence.POSSIBLE.name(),
						relation.filePath(), relation.line(), relation.sourceUrl(), "collection-relationship"));
				result.signals.add(new Signal(role, AnalysisCategory.ARCHITECTURE, Severity.LOW, Confidence.POSSIBLE, title,
						detail, "collection-relationship", "agent-performance", relation.filePath(), relation.line(),
						relation.sourceUrl(), "perf:" + relation.entity() + "." + relation.field(), null,
						"Check the fetch strategy and queries that load this entity (for example with query logging).", null));
			}
		}
		result.boundaries.add("Structural signals only: there is no profiling, query log or load data, so nothing here is a measured performance problem.");
		result.summary = result.items.size() + " structural performance signal" + (result.items.size() == 1 ? "" : "s") + ".";
		return finish(result, "performance", false);
	}

	// ── 6 impact ─────────────────────────────────────────────────────────────────────────────────

	private SpecialistResult impact(RunContext ctx, List<SpecialistResult> soFar) {
		SpecialistRole role = SpecialistRole.IMPACT;
		List<Signal> all = new ArrayList<>();
		soFar.forEach(r -> all.addAll(r.signals));
		Set<String> files = new LinkedHashSet<>();
		for (String file : correlator.topFiles(all, ctx.facts, properties.impactTargets() * 3)) {
			if (file.endsWith(".java") && files.size() < properties.impactTargets()) {
				files.add(file);
			}
		}
		if (files.isEmpty()) {
			return SpecialistResult.unavailable(role,
					"Impact analysis needs a ranked risk in a Java file; none was found, so nothing was analyzed.");
		}
		SpecialistResult result = new SpecialistResult(role);
		int unresolved = 0;
		int highest = 0;
		for (String file : files) {
			ToolOutcome outcome = steps.tool(ctx, role, "impact.analyze", Map.of("filePath", file));
			ImpactData data = outcome == null ? null : (ImpactData) outcome.data();
			if (data == null || !data.resolved()) {
				unresolved++;
				result.limitations.add(file + ": " + (data == null ? "the impact tool failed" : data.reason()));
				continue;
			}
			ctx.facts.impact.put(file, data);
			String level = data.riskLevel() == null ? "unknown" : data.riskLevel();
			String title = "Change impact of " + data.target();
			String detail = data.affectedComponents() + " affected components, " + data.endpoints() + " endpoints, " + data.tests()
					+ " tests; heuristic risk " + level + (data.riskScore() == null ? "" : " (" + data.riskScore() + "/" + data.riskMaxScore() + ")")
					+ ". The score is a heuristic, not a probability.";
			Severity severity = "HIGH".equalsIgnoreCase(level) ? Severity.MEDIUM : data.affectedComponents() > 0 ? Severity.INFO : null;
			if ("HIGH".equalsIgnoreCase(level)) {
				highest++;
			}
			result.items.add(new SpecialistItem(title, detail, severity, Confidence.DETECTED.name(), file, data.targetLine(),
					data.sourceUrl(), "impact"));
			result.facts.add(title + ": " + detail);
			data.limitations().stream().limit(3).forEach(result.boundaries::add);
		}
		if (ctx.facts.impact.isEmpty()) {
			return SpecialistResult.unavailable(role, "Impact analysis could not resolve any of " + files.size()
					+ " top-ranked file(s): " + String.join("; ", result.limitations));
		}
		result.degraded = unresolved > 0;
		result.issueCount = highest;
		result.summary = "Impact analysed for " + ctx.facts.impact.size() + " of " + files.size()
				+ " top-ranked file(s); " + highest + " with high heuristic risk.";
		boolean anyAffected = result.items.stream().anyMatch(i -> i.severity() != null);
		result.status = highest > 0 ? "ISSUES" : (anyAffected || result.degraded) ? "ATTENTION" : "PASS";
		return result;
	}

	// ── 7 tests ──────────────────────────────────────────────────────────────────────────────────

	private SpecialistResult tests(RunContext ctx) {
		SpecialistRole role = SpecialistRole.TEST;
		ToolOutcome testsOutcome = steps.tool(ctx, role, "tests.report", Map.of());
		TestsData tests = testsOutcome == null ? null : (TestsData) testsOutcome.data();
		ctx.facts.tests = tests;
		if (tests != null) {
			ctx.facts.allUntested = tests.untested();
		}
		FindingsData findings = findings(ctx, role, AnalysisCategory.TESTS);
		if (tests == null && findings == null) {
			return SpecialistResult.unavailable(role, "Test tools failed; see the audit trail.");
		}
		if ((findings == null || !findings.analyzed()) && (tests == null || tests.testClasses() == null)) {
			return SpecialistResult.unavailable(role,
					"Tests were not analyzed: " + (findings == null ? "no test analyzer result." : findings.sectionSummary()));
		}
		SpecialistResult result = fromFindings(role, findings != null && findings.analyzed() ? findings
				: new FindingsData(AnalysisCategory.TESTS, true, "COMPLETED", "", 0L, Map.of(), List.of(), false));
		if (tests != null) {
			result.facts.add("Test classes: " + (tests.testClasses() == null ? "not counted" : tests.testClasses())
					+ "; test methods: " + (tests.testMethods() == null ? "not counted" : tests.testMethods())
					+ "; classes without a test by naming convention: " + tests.untestedTotal());
			if (!tests.coverageAvailable()) {
				result.limitations.add("Coverage: " + tests.coverageMessage());
			}
		}
		result.boundaries.add("Tests are never executed. 'No test found' is by naming convention and test references, not proof that code is untested.");
		return finish(result, "tests", false);
	}

	// ── 8 documentation ──────────────────────────────────────────────────────────────────────────

	private SpecialistResult documentation(RunContext ctx) {
		SpecialistRole role = SpecialistRole.DOCUMENTATION;
		ToolOutcome docsOutcome = steps.tool(ctx, role, "files.docs", Map.of());
		if (docsOutcome == null) {
			return SpecialistResult.unavailable(role, "The documentation tool failed; see the audit trail.");
		}
		DocsData docs = (DocsData) docsOutcome.data();
		ctx.facts.docs = docs;
		SpecialistResult result = new SpecialistResult(role);
		result.facts.add("Documentation files: " + docs.docFiles() + "; README: " + (docs.readme() ? "present" : "absent"));
		if (!docs.readme()) {
			result.items.add(new SpecialistItem("No README found", "No file named README was recorded for this snapshot.",
					Severity.LOW, Confidence.DETECTED.name(), null, null, null, "no-readme"));
		}
		if (docs.docFiles() == 0) {
			result.items.add(new SpecialistItem("No documentation files", "The snapshot has no files classified as documentation.",
					Severity.LOW, Confidence.DETECTED.name(), null, null, null, "no-docs"));
		}
		result.summary = docs.docFiles() + " documentation files; README " + (docs.readme() ? "present" : "absent")
				+ "; contributing guide " + (docs.contributing() ? "present" : "absent") + ".";
		result.boundaries.add("Only file names are inspected; the quality or accuracy of documentation is not judged.");
		return finish(result, "documentation", false);
	}

	// ── shared ───────────────────────────────────────────────────────────────────────────────────

	private FindingsData findings(RunContext ctx, SpecialistRole role, AnalysisCategory category) {
		ToolOutcome outcome = steps.tool(ctx, role, "findings.list", Map.of("category", category.name()));
		return outcome == null ? null : (FindingsData) outcome.data();
	}

	private SpecialistResult fromFindings(SpecialistRole role, FindingsData findings) {
		SpecialistResult result = new SpecialistResult(role);
		addRows(result, role, findings.rows());
		if (findings.truncated()) {
			result.limitations.add("Only the " + findings.rows().size() + " most severe of " + findings.total()
					+ " findings were read.");
		}
		result.summary = findings.total() + " " + (findings.category() == null ? "" : findings.category().name().toLowerCase(Locale.ROOT).replace('_', ' ') + " ")
				+ "finding" + (findings.total() != null && findings.total() == 1 ? "" : "s") + ".";
		if (findings.countsBySeverity() != null) {
			result.facts.add("Findings by severity: " + findings.countsBySeverity());
		}
		return result;
	}

	private static void addRows(SpecialistResult result, SpecialistRole role, List<FindingRow> rows) {
		for (FindingRow row : rows) {
			result.items.add(new SpecialistItem(row.title(), row.evidenceText(), row.severity(), row.confidence().name(),
					row.filePath(), row.startLine(), row.sourceUrl(), row.ruleId()));
			result.signals.add(new Signal(role, row.category(), row.severity(), row.confidence(), row.title(),
					row.evidenceText(), row.ruleId(), row.analyzerId(), row.filePath(), row.startLine(), row.sourceUrl(),
					row.fingerprint(), row.id(), row.suggestedNextStep(), row.evidenceText()));
		}
	}

	/** Applies the documented status rule to the collected items. */
	private SpecialistResult finish(SpecialistResult result, String area, boolean degraded) {
		result.degraded |= degraded;
		if (degraded) {
			result.limitations.add("The " + area + " analysis was partial (an analyzer completed with warnings).");
		}
		long issues = result.items.stream()
			.filter(i -> i.severity() != null && i.severity().ordinal() <= Severity.MEDIUM.ordinal())
			.count();
		result.issueCount = (int) issues;
		boolean any = !result.items.isEmpty();
		result.status = issues > 0 ? "ISSUES" : (any || result.degraded) ? "ATTENTION" : "PASS";
		return result;
	}

}
