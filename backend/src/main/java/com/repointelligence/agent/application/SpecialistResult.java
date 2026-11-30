package com.repointelligence.agent.application;

import com.repointelligence.agent.api.InvestigationReportDTO.AdditionalEvidence;
import com.repointelligence.agent.api.InvestigationReportDTO.AiAssessment;
import com.repointelligence.agent.api.InvestigationReportDTO.SpecialistItem;
import com.repointelligence.agent.domain.SpecialistRole;
import com.repointelligence.ai.prompt.EvidenceBlock;
import java.util.ArrayList;
import java.util.List;

/**
 * What one specialist found. {@code status} is PASS, ATTENTION, ISSUES, UNAVAILABLE or SKIPPED by the rule in
 * {@link SpecialistWorkflows}: UNAVAILABLE when its data was not analyzed (never "0 issues"), ISSUES when an
 * item has severity MEDIUM or higher, ATTENTION for lower-severity items or an incomplete analysis, else PASS.
 *
 * @param degraded the analysis behind it was incomplete (a failed or partial analyzer); it forces at least ATTENTION
 * @param boundaries what this kind of analysis can never tell (listed under "uncertainty", never a status)
 * @param facts compact deterministic lines handed to the model as evidence
 */
final class SpecialistResult {

	final SpecialistRole role;

	String status;

	int issueCount;

	String summary;

	final List<SpecialistItem> items = new ArrayList<>();

	final List<Signal> signals = new ArrayList<>();

	final List<String> limitations = new ArrayList<>();

	final List<String> boundaries = new ArrayList<>();

	final List<String> facts = new ArrayList<>();

	final List<EvidenceBlock> extraEvidence = new ArrayList<>();

	final List<AdditionalEvidence> additional = new ArrayList<>();

	AiAssessment ai;

	boolean degraded;

	SpecialistResult(SpecialistRole role) {
		this.role = role;
	}

	boolean usable() {
		return !"UNAVAILABLE".equals(status) && !"SKIPPED".equals(status);
	}

	static SpecialistResult unavailable(SpecialistRole role, String reason) {
		SpecialistResult result = new SpecialistResult(role);
		result.status = "UNAVAILABLE";
		result.summary = reason;
		result.limitations.add(reason);
		return result;
	}

	static SpecialistResult skipped(SpecialistRole role, String reason) {
		SpecialistResult result = new SpecialistResult(role);
		result.status = "SKIPPED";
		result.summary = reason;
		result.limitations.add(reason);
		return result;
	}

}
