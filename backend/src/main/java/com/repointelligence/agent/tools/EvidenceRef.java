package com.repointelligence.agent.tools;

/**
 * Where a statement comes from: a file range at the snapshot's commit, or a named fact (e.g. a section of the
 * report). {@code kind} says which tool or source produced it.
 */
public record EvidenceRef(String kind, String label, String filePath, Integer startLine, Integer endLine,
		String sourceUrl) {

	public static EvidenceRef file(String kind, String label, String filePath, Integer line, String sourceUrl) {
		return new EvidenceRef(kind, label, filePath, line, line, sourceUrl);
	}

	public static EvidenceRef fact(String kind, String label) {
		return new EvidenceRef(kind, label, null, null, null, null);
	}

}
