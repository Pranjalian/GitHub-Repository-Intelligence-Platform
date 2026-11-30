package com.repointelligence.report.api;

import java.util.List;

/**
 * CWE ids and OWASP Top 10 (2021) categories mapped by this platform from the rule that raised a finding (a fixed
 * table, not reported by the scanner, never guessed). Empty lists when the rule has no mapping.
 */
public record FindingTagsDTO(List<String> cwe, List<String> owasp) {

	public static final FindingTagsDTO NONE = new FindingTagsDTO(List.of(), List.of());

}
