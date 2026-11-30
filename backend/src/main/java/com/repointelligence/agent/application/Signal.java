package com.repointelligence.agent.application;

import com.repointelligence.agent.domain.SpecialistRole;
import com.repointelligence.common.model.AnalysisCategory;
import com.repointelligence.common.model.Confidence;
import com.repointelligence.common.model.Severity;

/**
 * One rankable observation of a specialist, taken from a stored finding or a structural fact. Several signals
 * about the same issue (same fingerprint) are merged by the {@link RiskCorrelator}.
 */
record Signal(SpecialistRole role, AnalysisCategory category, Severity severity, Confidence confidence, String title,
		String description, String ruleId, String analyzerId, String filePath, Integer line, String sourceUrl,
		String fingerprint, String findingId, String remedy, String evidenceText) {
}
