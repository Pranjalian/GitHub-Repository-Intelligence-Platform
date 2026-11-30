package com.repointelligence.agent.application;

import com.repointelligence.agent.AgentProperties;
import com.repointelligence.agent.api.InvestigationReportDTO.Criterion;
import com.repointelligence.agent.api.InvestigationReportDTO.FactorDefinition;
import com.repointelligence.agent.api.InvestigationReportDTO.ItemEvidence;
import com.repointelligence.agent.api.InvestigationReportDTO.Link;
import com.repointelligence.agent.api.InvestigationReportDTO.PriorityItem;
import com.repointelligence.agent.api.InvestigationReportDTO.PriorityModel;
import com.repointelligence.agent.domain.SpecialistRole;
import com.repointelligence.agent.tools.ToolData.ImpactData;
import com.repointelligence.common.model.AnalysisCategory;
import com.repointelligence.common.model.Confidence;
import com.repointelligence.common.model.Severity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Component;

/**
 * Correlates and ranks what the specialists found. Two steps, both deterministic:
 * <ol>
 * <li><b>Dedupe</b>: signals with the same fingerprint are the same issue seen by several analyzers or
 * specialists and are merged (highest severity, best confidence, every analyzer and role kept); signals without
 * a fingerprint are keyed by category, rule, file and line. Then repeats of one rule in one file are grouped into
 * one risk with an occurrence count.</li>
 * <li><b>Score</b> each risk out of {@value #MAX_SCORE} with the visible factors of {@link #MODEL}; the factor
 * values and points are returned with every item. Ties break by severity, file, rule, so the same commit gives
 * the same ranking.</li>
 * </ol>
 * The score is a triage aid, not a probability and not a health score.
 */
@Component
class RiskCorrelator {

	static final int MAX_SCORE = 100;

	private static final Map<Severity, Integer> SEVERITY_POINTS = new EnumMap<>(Severity.class);

	private static final Map<Confidence, Integer> CONFIDENCE_POINTS = new EnumMap<>(Confidence.class);

	static {
		SEVERITY_POINTS.put(Severity.CRITICAL, 45);
		SEVERITY_POINTS.put(Severity.HIGH, 34);
		SEVERITY_POINTS.put(Severity.MEDIUM, 22);
		SEVERITY_POINTS.put(Severity.LOW, 9);
		SEVERITY_POINTS.put(Severity.INFO, 2);
		CONFIDENCE_POINTS.put(Confidence.DETECTED, 10);
		CONFIDENCE_POINTS.put(Confidence.LIKELY, 7);
		CONFIDENCE_POINTS.put(Confidence.POSSIBLE, 3);
		CONFIDENCE_POINTS.put(Confidence.NOT_VERIFIED, 0);
	}

	/** The scoring model, shown in the report as it is applied. */
	static final PriorityModel MODEL = new PriorityModel(
			"score = severity + confidence + recurrence + corroboration + exposure + blast radius + test gap (maximum "
					+ MAX_SCORE + "); ties break by severity, then file, then rule",
			MAX_SCORE,
			List.of(new FactorDefinition("severity", "Severity", 45,
					"As stored by the analyzer: CRITICAL 45, HIGH 34, MEDIUM 22, LOW 9, INFO 2."),
					new FactorDefinition("confidence", "Confidence", 10,
							"DETECTED 10, LIKELY 7, POSSIBLE 3, NOT_VERIFIED 0."),
					new FactorDefinition("recurrence", "Recurrence", 8,
							"The same rule in the same file: 2 points for each repeat after the first, up to 8."),
					new FactorDefinition("corroboration", "Corroboration", 10,
							"Other categories that also flag the same file: 5 points each, up to 10."),
					new FactorDefinition("exposure", "Exposure", 10,
							"The file handles a REST endpoint: 10. Not evaluated (0) when no architecture analysis exists."),
					new FactorDefinition("blast-radius", "Blast radius", 12,
							"Affected components from the impact analysis of that file, one point each, up to 12. Only the top-ranked Java files are analysed."),
					new FactorDefinition("test-gap", "Test gap", 5,
							"No test found for the file's class by naming convention: 5. Not evaluated (0) when tests were not analyzed.")));

	private final AgentProperties properties;

	RiskCorrelator(AgentProperties properties) {
		this.properties = properties;
	}

	/** One merged and grouped risk before scoring. */
	private static final class Group {

		Signal first;

		Severity severity;

		Confidence confidence;

		int occurrences;

		final Set<String> analyzers = new TreeSet<>();

		final Set<SpecialistRole> roles = new LinkedHashSet<>();

		final List<Integer> lines = new ArrayList<>();

		Group(Signal first) {
			this.first = first;
			this.severity = first.severity();
			this.confidence = first.confidence();
		}

	}

	List<PriorityItem> rank(List<Signal> signals, RunContext.Facts facts) {
		return rank(signals, facts, properties.maxPriorityItems());
	}

	List<PriorityItem> rank(List<Signal> signals, RunContext.Facts facts, int limit) {
		// 1. same issue seen more than once
		Map<String, Signal> merged = new LinkedHashMap<>();
		Map<String, Set<String>> analyzersByKey = new LinkedHashMap<>();
		Map<String, Set<SpecialistRole>> rolesByKey = new LinkedHashMap<>();
		for (Signal signal : signals) {
			if (signal.severity() == null) {
				continue;
			}
			String key = signal.fingerprint() != null ? "fp:" + signal.fingerprint()
					: "k:" + signal.category() + "|" + signal.ruleId() + "|" + signal.filePath() + "|" + signal.line();
			Signal kept = merged.get(key);
			if (kept == null || signal.severity().ordinal() < kept.severity().ordinal()) {
				merged.put(key, signal);
			}
			analyzersByKey.computeIfAbsent(key, k -> new TreeSet<>()).add(String.valueOf(signal.analyzerId()));
			rolesByKey.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(signal.role());
		}
		// 2. repeats of one rule in one file become one risk
		Map<String, Group> groups = new LinkedHashMap<>();
		for (Map.Entry<String, Signal> entry : merged.entrySet()) {
			Signal signal = entry.getValue();
			String key = signal.category() + "|" + signal.ruleId() + "|" + signal.filePath();
			Group group = groups.computeIfAbsent(key, k -> new Group(signal));
			group.occurrences++;
			if (signal.severity().ordinal() < group.severity.ordinal()) {
				group.severity = signal.severity();
				group.first = signal;
			}
			if (signal.confidence().ordinal() < group.confidence.ordinal()) {
				group.confidence = signal.confidence();
			}
			group.analyzers.addAll(analyzersByKey.get(entry.getKey()));
			group.roles.addAll(rolesByKey.get(entry.getKey()));
			if (signal.line() != null) {
				group.lines.add(signal.line());
			}
		}
		// categories per file, for corroboration
		Map<String, Set<AnalysisCategory>> categoriesByFile = new LinkedHashMap<>();
		for (Group group : groups.values()) {
			if (group.first.filePath() != null) {
				categoriesByFile.computeIfAbsent(group.first.filePath(), f -> new TreeSet<>()).add(group.first.category());
			}
		}
		List<Scored> scored = new ArrayList<>();
		for (Group group : groups.values()) {
			scored.add(score(group, categoriesByFile, facts));
		}
		scored.sort(Comparator.comparingInt((Scored s) -> -s.score)
			.thenComparingInt(s -> s.group.severity.ordinal())
			.thenComparing(s -> String.valueOf(s.group.first.filePath()))
			.thenComparing(s -> String.valueOf(s.group.first.ruleId()))
			.thenComparingInt(s -> s.group.first.line() == null ? 0 : s.group.first.line()));
		List<PriorityItem> items = new ArrayList<>();
		for (int i = 0; i < Math.min(limit, scored.size()); i++) {
			items.add(toItem(i + 1, scored.get(i)));
		}
		return items;
	}

	/** The files of the top-ranked risks, most important first (used to pick impact targets). */
	List<String> topFiles(List<Signal> signals, RunContext.Facts facts, int limit) {
		Set<String> files = new LinkedHashSet<>();
		for (PriorityItem item : rank(signals, facts, 200)) {
			if (item.evidence().filePath() != null) {
				files.add(item.evidence().filePath());
			}
			if (files.size() >= limit) {
				break;
			}
		}
		return List.copyOf(files);
	}

	private record Scored(Group group, int score, List<Criterion> criteria, Set<String> alsoRoles) {
	}

	private Scored score(Group group, Map<String, Set<AnalysisCategory>> categoriesByFile, RunContext.Facts facts) {
		Signal s = group.first;
		List<Criterion> criteria = new ArrayList<>();
		int severity = SEVERITY_POINTS.get(group.severity);
		criteria.add(new Criterion("severity", "Severity", group.severity.name(), severity, 45,
				"Severity as stored by " + s.analyzerId() + "."));
		int confidence = CONFIDENCE_POINTS.get(group.confidence);
		criteria.add(new Criterion("confidence", "Confidence", group.confidence.name(), confidence, 10,
				"How sure the analyzer is."));
		int recurrence = Math.min(8, 2 * (group.occurrences - 1));
		criteria.add(new Criterion("recurrence", "Recurrence", group.occurrences + " occurrence" + (group.occurrences == 1 ? "" : "s"),
				recurrence, 8, "Same rule, same file."));
		int others = s.filePath() == null ? 0 : categoriesByFile.getOrDefault(s.filePath(), Set.of()).size() - 1;
		int corroboration = Math.min(10, 5 * Math.max(0, others));
		criteria.add(new Criterion("corroboration", "Corroboration",
				others <= 0 ? "no other category" : others + " other categor" + (others == 1 ? "y" : "ies"), corroboration, 10,
				"Other categories that also flag this file."));
		int exposure = 0;
		String exposureValue = "not evaluated";
		if (facts.architecture != null && facts.architecture.supported() && s.filePath() != null) {
			boolean endpoint = facts.architecture.endpointFiles().contains(s.filePath());
			exposure = endpoint ? 10 : 0;
			exposureValue = endpoint ? "REST endpoint handler" : "not an endpoint file";
		}
		criteria.add(new Criterion("exposure", "Exposure", exposureValue, exposure, 10,
				"Files that serve HTTP endpoints are reachable from outside."));
		int blast = 0;
		String blastValue = "not analyzed";
		ImpactData impact = s.filePath() == null ? null : facts.impact.get(s.filePath());
		if (impact != null && impact.resolved()) {
			blast = Math.min(12, impact.affectedComponents());
			blastValue = impact.affectedComponents() + " affected components"
					+ (impact.riskLevel() == null ? "" : " (heuristic risk " + impact.riskLevel() + ")");
		}
		criteria.add(new Criterion("blast-radius", "Blast radius", blastValue, blast, 12,
				"From the impact analysis of the file's main type."));
		int testGap = 0;
		String testValue = "not evaluated";
		if (facts.tests != null && s.filePath() != null && s.filePath().endsWith(".java")) {
			String simple = s.filePath().substring(s.filePath().lastIndexOf('/') + 1).replace(".java", "");
			boolean untested = facts.allUntested.stream().anyMatch(n -> n.equals(simple) || n.endsWith("." + simple));
			testGap = untested ? 5 : 0;
			testValue = untested ? "no test found by naming convention" : "a test was found or the class is not listed";
		}
		criteria.add(new Criterion("test-gap", "Test gap", testValue, testGap, 5,
				"By naming convention and test references; tests are not run."));
		int total = criteria.stream().mapToInt(Criterion::points).sum();
		Set<String> roles = new LinkedHashSet<>();
		group.roles.forEach(r -> roles.add(r.title()));
		return new Scored(group, total, criteria, roles);
	}

	private PriorityItem toItem(int rank, Scored scored) {
		Group g = scored.group;
		Signal s = g.first;
		List<String> roles = new ArrayList<>(scored.alsoRoles);
		String area = roles.isEmpty() ? s.role().title() : roles.get(0);
		List<String> also = roles.size() > 1 ? roles.subList(1, roles.size()) : List.of();
		List<Link> links = new ArrayList<>();
		if (s.findingId() != null) {
			links.add(new Link("finding", "Finding", s.findingId(), s.filePath(), s.line(), s.sourceUrl(), null));
		}
		if (s.filePath() != null && s.filePath().endsWith(".java")) {
			links.add(new Link("impact", "Impact analysis", null, s.filePath(), null, null, null));
		}
		if (s.filePath() != null) {
			String name = s.filePath().substring(s.filePath().lastIndexOf('/') + 1).replaceAll("\\..*$", "");
			if (name.matches("[A-Za-z_$][A-Za-z0-9_$]*")) {
				links.add(new Link("search", "Search symbol", null, null, null, null, name));
			}
		}
		String remedy = s.remedy() != null && !s.remedy().isBlank() ? s.remedy()
				: "Review the finding at its location, fix it at the source and re-run the analysis to confirm it is gone.";
		String title = g.occurrences > 1 ? s.title() + " (" + g.occurrences + " occurrences)" : s.title();
		ItemEvidence evidence = new ItemEvidence(s.filePath(), s.line(), s.sourceUrl(), g.occurrences, s.ruleId(),
				List.copyOf(g.analyzers), g.confidence.name(), s.evidenceText(), s.fingerprint());
		return new PriorityItem(rank, scored.score, MAX_SCORE, g.severity, area, also, title, s.description(), evidence, remedy,
				scored.criteria, links, null);
	}

}
