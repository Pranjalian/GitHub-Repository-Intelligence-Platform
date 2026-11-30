package com.repointelligence.agent.tools;

import com.repointelligence.common.model.AnalysisCategory;
import com.repointelligence.common.model.Confidence;
import com.repointelligence.common.model.Severity;
import java.util.List;
import java.util.Map;

/** The typed results of the tools. They are serialised into the audit trail as they are. */
public final class ToolData {

	private ToolData() {
	}

	/** One stored finding, compact. {@code evidenceText} is a bounded rendering of the analyzer's own evidence. */
	public record FindingRow(String id, Severity severity, Confidence confidence, AnalysisCategory category, String title,
			String ruleId, String analyzerId, String filePath, Integer startLine, Integer endLine, String module,
			String fingerprint, String suggestedNextStep, String sourceUrl, String evidenceText) {
	}

	/**
	 * Findings of one category. {@code analyzed} is false when no analyzer of the category completed: then
	 * {@code total} and the counts are unknown (null / empty), never zero.
	 */
	public record FindingsData(AnalysisCategory category, boolean analyzed, String sectionStatus, String sectionSummary,
			Long total, Map<String, Long> countsBySeverity, List<FindingRow> rows, boolean truncated) {
	}

	public record SectionRow(String category, String status, Map<String, Long> countsBySeverity, String summary) {
	}

	public record OverviewData(List<String> technologies, int moduleCount, List<String> modules, List<String> entryPoints,
			List<SectionRow> sections, List<String> limitations, Long dependencyCount, Integer totalFiles,
			Map<String, Object> filesByType) {
	}

	public record VulnerableDependency(String name, String version, List<String> ids, String manifestPath) {
	}

	/** {@code checked} is false when no dependency was looked up (the lookup is off by default): "not checked", not "safe". */
	public record VulnerabilityData(boolean checked, long total, long vulnerable, long notChecked, long notCheckable,
			List<VulnerableDependency> items) {
	}

	/** A collection-valued entity relationship: a place where lazy loading and fetch strategy matter. */
	public record CollectionRelation(String entity, String field, String type, String target, String filePath,
			Integer line, String sourceUrl) {
	}

	public record ArchitectureData(boolean supported, String status, List<String> unsupported, Map<String, Long> summary,
			int cycles, List<String> endpointFiles, List<CollectionRelation> collectionRelations,
			List<String> limitations) {
	}

	public record TestsData(Integer testClasses, Integer testMethods, int untestedTotal, List<String> untested,
			boolean coverageAvailable, String coverageMessage, Double lineCoveragePercent) {
	}

	public record ImpactData(boolean resolved, String reason, String target, String targetFile, Integer targetLine,
			String riskLevel, Integer riskScore, Integer riskMaxScore, int affectedComponents, int endpoints, int tests,
			int modules, List<String> topComponents, List<String> limitations, boolean truncated, String sourceUrl) {
	}

	public record SearchHit(String name, String qualifiedName, String filePath, Integer line, String sourceUrl) {
	}

	public record SearchData(String query, String status, String reason, List<SearchHit> hits) {
	}

	public record DocsData(int docFiles, boolean readme, boolean contributing, boolean changelog, List<String> samples) {
	}

	public record ExcerptData(String filePath, Integer startLine, Integer endLine, boolean available, String reason,
			String text) {
	}

	public record ScopeData(String owner, String repo, String commitSha, String analysisRunId, boolean pinnedRunIsLatest) {
	}

}
