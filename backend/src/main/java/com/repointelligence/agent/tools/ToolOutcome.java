package com.repointelligence.agent.tools;

import java.util.List;

/**
 * What a tool returned: typed {@code data} for the calling specialist, {@code auditData} (what is written to
 * the audit trail; the same object unless the tool must not leave its raw output there, e.g. source text),
 * a one-line {@code summary}, the evidence it rests on, and warnings (limits it hit, things it could not do).
 */
public record ToolOutcome(Object data, Object auditData, String summary, List<EvidenceRef> evidence,
		List<String> warnings) {

	public static ToolOutcome of(Object data, String summary, List<EvidenceRef> evidence) {
		return new ToolOutcome(data, data, summary, evidence, List.of());
	}

	public static ToolOutcome of(Object data, Object auditData, String summary, List<EvidenceRef> evidence) {
		return new ToolOutcome(data, auditData, summary, evidence, List.of());
	}

	public ToolOutcome withWarnings(List<String> more) {
		return new ToolOutcome(data, auditData, summary, evidence, more);
	}

}
