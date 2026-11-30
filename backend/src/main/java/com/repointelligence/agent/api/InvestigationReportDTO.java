package com.repointelligence.agent.api;

import com.repointelligence.common.model.Severity;
import java.util.List;
import java.util.Map;

/**
 * The consolidated report of one investigation. Every statement is either DETERMINISTIC (computed from stored
 * analysis results) or AI (written by a model, marked as such, from evidence it was given); the two are never
 * mixed in one string. Nothing here is a confidence percentage or a health score.
 */
public record InvestigationReportDTO(String type, String title, String status, String partialReason,
		ExecutiveAbstract executiveAbstract, Kpis kpis, PriorityModel priorityModel, List<PriorityItem> priorities,
		Provenance provenance, List<SpecialistSection> specialists, List<String> uncertainties, List<NextStep> nextSteps,
		AiInfo ai) {

	/** @param origin DETERMINISTIC or AI */
	public record Statement(String text, String origin, List<String> evidence) {
	}

	public record ExecutiveAbstract(List<Statement> statements, int deterministicFacts, int aiStatements) {
	}

	/**
	 * @param findingsByCategory per category the counts by severity; a category that was not analyzed is
	 * {@code null}, never zeros
	 */
	public record Kpis(Map<String, Map<String, Long>> findingsByCategory, VulnerabilityKpi vulnerabilities,
			CoverageKpi coverage, Integer testClasses) {
	}

	/** @param status CHECKED, NOT_CHECKED or NOT_ANALYZED; {@code vulnerable} is null unless CHECKED */
	public record VulnerabilityKpi(String status, Long vulnerable, Long total, String note) {
	}

	/** @param status AVAILABLE or UNAVAILABLE; {@code linePercent} is null unless AVAILABLE */
	public record CoverageKpi(String status, Double linePercent, String note) {
	}

	public record PriorityModel(String formula, int maxScore, List<FactorDefinition> factors) {
	}

	public record FactorDefinition(String id, String label, int maxPoints, String description) {
	}

	public record Criterion(String id, String label, String value, int points, int maxPoints, String explanation) {
	}

	public record ItemEvidence(String filePath, Integer line, String sourceUrl, int occurrences, String ruleId,
			List<String> analyzers, String confidence, String excerpt, String fingerprint) {
	}

	/** @param kind finding, impact, source or search */
	public record Link(String kind, String label, String findingId, String filePath, Integer line, String sourceUrl,
			String query) {
	}

	/**
	 * @param aiNote a model's one-line remark on this item (never changes rank, score or severity); null without AI
	 */
	public record PriorityItem(int rank, int score, int maxScore, Severity severity, String area, List<String> alsoFlaggedBy,
			String title, String description, ItemEvidence evidence, String remedy, List<Criterion> criteria,
			List<Link> links, String aiNote) {
	}

	public record FactExtract(String excerpt, String reference, String sourceUrl) {
	}

	public record AiReasoning(String role, String text, String provider, String model, Long latencyMs, boolean fromCache,
			Integer stepOrdinal) {
	}

	public record Provenance(List<FactExtract> deterministic, List<AiReasoning> aiReasoning) {
	}

	/** @param status PASS, ATTENTION, ISSUES, UNAVAILABLE or SKIPPED (see the documented rule in the plan) */
	public record SpecialistSection(String role, int number, String title, String status, int issueCount, String summary,
			List<SpecialistItem> items, List<String> tools, List<String> limitations, AiAssessment ai,
			List<AdditionalEvidence> additionalEvidence, List<Integer> stepOrdinals) {
	}

	public record SpecialistItem(String title, String detail, Severity severity, String confidence, String filePath,
			Integer line, String sourceUrl, String ruleId) {
	}

	public record AiAssessment(String text, List<Concern> concerns, String provider, String model, Long latencyMs,
			Integer stepOrdinal) {
	}

	public record Concern(String title, String explanation) {
	}

	/** A read-only follow-up the model asked for and the backend allowed (or refused). */
	public record AdditionalEvidence(String tool, String target, String status, String summary, Integer stepOrdinal) {
	}

	public record NextStep(String title, String command, String note) {
	}

	/** @param status OK, UNAVAILABLE, SKIPPED (budget), or a failure status of the model call */
	public record AiInfo(String status, String reason, String provider, String model, String promptVersion, int calls,
			int tokens) {
	}

}
