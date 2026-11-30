package com.repointelligence.agent.application;

import com.repointelligence.agent.api.InvestigationReportDTO;
import com.repointelligence.agent.api.InvestigationReportDTO.AiInfo;
import com.repointelligence.agent.api.InvestigationReportDTO.AiReasoning;
import com.repointelligence.agent.api.InvestigationReportDTO.CoverageKpi;
import com.repointelligence.agent.api.InvestigationReportDTO.ExecutiveAbstract;
import com.repointelligence.agent.api.InvestigationReportDTO.FactExtract;
import com.repointelligence.agent.api.InvestigationReportDTO.Kpis;
import com.repointelligence.agent.api.InvestigationReportDTO.NextStep;
import com.repointelligence.agent.api.InvestigationReportDTO.PriorityItem;
import com.repointelligence.agent.api.InvestigationReportDTO.Provenance;
import com.repointelligence.agent.api.InvestigationReportDTO.SpecialistSection;
import com.repointelligence.agent.api.InvestigationReportDTO.Statement;
import com.repointelligence.agent.api.InvestigationReportDTO.VulnerabilityKpi;
import com.repointelligence.agent.domain.InvestigationType;
import com.repointelligence.report.api.ConsolidatedReportDTO;
import com.repointelligence.report.api.ReportSectionDTO;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Builds the consolidated report from the specialists' results, the ranked risks and the optional AI synthesis.
 * Deterministic facts and AI statements are kept apart: each statement carries its origin, and AI text is never
 * merged into a deterministic one. With no AI the report is the deterministic prioritised summary.
 */
@Component
class ReportAssembler {

	/** What the synthesis step contributed. */
	record Synthesis(String summary, List<String> nextSteps, List<String> uncertainties, String provider, String model,
			Long latencyMs, boolean fromCache, Integer ordinal) {
	}

	InvestigationReportDTO assemble(RunContext ctx, InvestigationType type, List<SpecialistResult> results,
			List<PriorityItem> priorities, Synthesis synthesis, String partialReason, String aiStatus, String aiReason,
			String provider, String model) {
		ConsolidatedReportDTO report = ctx.tool.report().get();
		Kpis kpis = kpis(ctx, report);
		List<Statement> statements = new ArrayList<>();
		String sha = ctx.tool.commitSha().substring(0, 7);
		statements.add(new Statement(
				"Scope: " + ctx.tool.owner() + "/" + ctx.tool.repo() + " at commit " + sha + ", " + report.technologies().size()
						+ " technologies and " + report.structure().modules().size() + " modules detected.",
				"DETERMINISTIC", List.of("scope.confirm")));
		for (Map.Entry<String, Map<String, Long>> entry : kpis.findingsByCategory().entrySet()) {
			statements.add(new Statement(categoryFact(entry.getKey(), entry.getValue()), "DETERMINISTIC",
					List.of("findings.list")));
		}
		statements.add(new Statement(kpis.vulnerabilities().note(), "DETERMINISTIC", List.of("dependencies.vulnerable")));
		if (ctx.facts.tests != null || kpis.coverage() != null) {
			statements.add(new Statement(kpis.coverage().note(), "DETERMINISTIC", List.of("tests.report")));
		}
		if (priorities.isEmpty()) {
			statements.add(new Statement("No risk could be ranked: the analyzed categories reported no findings with a severity.",
					"DETERMINISTIC", List.of()));
		}
		else {
			PriorityItem top = priorities.get(0);
			statements.add(new Statement(priorities.size() + " risk" + (priorities.size() == 1 ? "" : "s") + " ranked by the scoring model; the first is \""
					+ top.title() + "\" (" + top.severity() + ", score " + top.score() + "/" + top.maxScore() + ").",
					"DETERMINISTIC", List.of("correlation")));
		}
		long unavailable = results.stream().filter(r -> "UNAVAILABLE".equals(r.status) || "SKIPPED".equals(r.status)).count();
		if (unavailable > 0) {
			statements.add(new Statement(unavailable + " of " + results.size()
					+ " specialists could not produce a result (not analyzed, failed or skipped); see their sections.",
					"DETERMINISTIC", List.of()));
		}
		int deterministic = statements.size();
		int ai = 0;
		if (synthesis != null && synthesis.summary() != null) {
			statements.add(new Statement(synthesis.summary(), "AI", List.of("ai.investigate-synthesis")));
			ai++;
		}
		ai += (int) priorities.stream().filter(p -> p.aiNote() != null).count();
		ai += (int) results.stream().filter(r -> r.ai != null).count();

		List<SpecialistSection> sections = new ArrayList<>();
		List<AiReasoning> reasoning = new ArrayList<>();
		for (SpecialistResult result : results) {
			sections.add(new SpecialistSection(result.role.name(), result.role.number(), result.role.title(), result.status,
					result.issueCount, result.summary, result.items.stream().limit(50).toList(),
					ctx.toolsUsed.getOrDefault(result.role, List.of()), List.copyOf(result.limitations), result.ai,
					List.copyOf(result.additional), ctx.stepOrdinals.getOrDefault(result.role, List.of())));
			if (result.ai != null) {
				reasoning.add(new AiReasoning(result.role.title(), result.ai.text(), result.ai.provider(), result.ai.model(),
						result.ai.latencyMs(), false, result.ai.stepOrdinal()));
			}
		}
		if (synthesis != null && synthesis.summary() != null) {
			reasoning.add(new AiReasoning("Synthesis", synthesis.summary(), synthesis.provider(), synthesis.model(),
					synthesis.latencyMs(), synthesis.fromCache(), synthesis.ordinal()));
		}
		List<FactExtract> facts = new ArrayList<>();
		for (PriorityItem item : priorities.stream().limit(5).toList()) {
			String reference = item.evidence().filePath() == null ? item.area()
					: item.evidence().filePath() + (item.evidence().line() == null ? "" : ":" + item.evidence().line());
			facts.add(new FactExtract(item.evidence().excerpt() != null ? item.evidence().excerpt() : item.title(), reference,
					item.evidence().sourceUrl()));
		}

		Set<String> uncertainties = new LinkedHashSet<>();
		for (SpecialistResult result : results) {
			result.limitations.stream().limit(6).forEach(uncertainties::add);
			result.boundaries.stream().limit(4).forEach(uncertainties::add);
		}
		uncertainties.add("Repository code is never executed or compiled; every statement comes from static analysis of the stored results.");
		if (synthesis != null) {
			synthesis.uncertainties().forEach(u -> uncertainties.add("AI: " + u));
		}
		List<NextStep> nextSteps = nextSteps(ctx, report, priorities);
		if (synthesis != null) {
			synthesis.nextSteps().forEach(s -> nextSteps.add(new NextStep(s, null, "Written by the model; verify before acting.")));
		}
		AiInfo aiInfo = new AiInfo(aiStatus, aiReason, provider, model, "investigate-specialist.v1 / investigate-synthesis.v1",
				ctx.aiCalls, ctx.tokens);
		return new InvestigationReportDTO(type.name(), "Investigation Report: " + type.title(),
				partialReason == null ? "FINAL" : "PARTIAL", partialReason,
				new ExecutiveAbstract(statements, deterministic, ai), kpis, RiskCorrelator.MODEL, priorities,
				new Provenance(facts, reasoning), sections, new ArrayList<>(uncertainties).stream().limit(40).toList(),
				nextSteps, aiInfo);
	}

	private Kpis kpis(RunContext ctx, ConsolidatedReportDTO report) {
		Map<String, Map<String, Long>> byCategory = new LinkedHashMap<>();
		for (ReportSectionDTO section : report.sections()) {
			switch (section.category()) {
				case ARCHITECTURE, CODE_QUALITY, SECURITY, TESTS, DEPENDENCIES -> {
					Map<String, Long> counts = null;
					if (section.findingCountsBySeverity() != null) {
						counts = new LinkedHashMap<>();
						for (var e : section.findingCountsBySeverity().entrySet()) {
							counts.put(e.getKey().name(), e.getValue());
						}
					}
					byCategory.put(section.category().name(), counts);
				}
				default -> {
				}
			}
		}
		var v = ctx.facts.vulnerabilities;
		VulnerabilityKpi vulnerability;
		if (report.dependencyCount() == null) {
			vulnerability = new VulnerabilityKpi("NOT_ANALYZED", null, null,
					"Dependencies were not analyzed, so known vulnerabilities were not checked.");
		}
		else if (v != null && v.checked()) {
			vulnerability = new VulnerabilityKpi("CHECKED", v.vulnerable(), v.total(),
					v.vulnerable() + " of " + v.total() + " dependencies have known vulnerabilities (OSV lookup); "
							+ "dependencies that could not be looked up are not reported as safe.");
		}
		else {
			vulnerability = new VulnerabilityKpi("NOT_CHECKED", null, report.dependencyCount(),
					"Known vulnerabilities were not checked (the lookup is off by default); " + report.dependencyCount()
							+ " dependencies are listed but not reported as safe.");
		}
		var t = ctx.facts.tests;
		CoverageKpi coverage;
		if (t != null && t.coverageAvailable() && t.lineCoveragePercent() != null) {
			coverage = new CoverageKpi("AVAILABLE", t.lineCoveragePercent(),
					"Line coverage " + t.lineCoveragePercent() + "% from a coverage report committed to the repository (it may be stale).");
		}
		else {
			coverage = new CoverageKpi("UNAVAILABLE", null,
					"Coverage is unavailable: " + (t == null ? "tests were not analyzed in this investigation." : t.coverageMessage()));
		}
		return new Kpis(byCategory, vulnerability, coverage, t == null ? null : t.testClasses());
	}

	private static String categoryFact(String category, Map<String, Long> counts) {
		String label = category.toLowerCase(Locale.ROOT).replace('_', ' ');
		if (counts == null) {
			return label + ": not analyzed (no count is shown, not even zero).";
		}
		long total = counts.values().stream().mapToLong(Long::longValue).sum();
		StringBuilder text = new StringBuilder(label).append(": ").append(total).append(" finding").append(total == 1 ? "" : "s");
		if (total > 0) {
			text.append(" (");
			boolean first = true;
			for (var e : counts.entrySet()) {
				if (e.getValue() > 0) {
					text.append(first ? "" : ", ").append(e.getValue()).append(' ').append(e.getKey());
					first = false;
				}
			}
			text.append(')');
		}
		return text.append('.').toString();
	}

	/** Commands built from fixed templates with validated identifiers. They are shown, never executed. */
	private List<NextStep> nextSteps(RunContext ctx, ConsolidatedReportDTO report, List<PriorityItem> priorities) {
		List<NextStep> steps = new ArrayList<>();
		boolean maven = report.technologies().stream().anyMatch(t -> t.name().toLowerCase(Locale.ROOT).contains("maven"));
		if (maven) {
			Set<String> classes = new LinkedHashSet<>();
			for (PriorityItem item : priorities) {
				String file = item.evidence().filePath();
				if (file != null && file.endsWith(".java") && classes.size() < 3) {
					String simple = file.substring(file.lastIndexOf('/') + 1).replace(".java", "");
					if (simple.matches("[A-Za-z_$][A-Za-z0-9_$]{0,100}")) {
						classes.add(simple);
					}
				}
			}
			for (String simple : classes) {
				steps.add(new NextStep("Run the tests around " + simple, "./mvnw -B test -Dtest='" + simple + "*'",
						"Shown, not executed. Adjust the pattern to your test names."));
			}
			if (ctx.facts.tests != null && !ctx.facts.tests.coverageAvailable()) {
				steps.add(new NextStep("Produce a coverage report", "./mvnw -B verify",
						"Shown, not executed. Needs the JaCoCo plugin; commit the report to see coverage here."));
			}
		}
		steps.add(new NextStep("Confirm a fix", null,
				"After fixing a risk, analyse the repository again from Add Repository and open a new investigation."));
		return steps;
	}

}
