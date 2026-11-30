package com.repointelligence.report.application;

import com.repointelligence.report.api.FindingTagsDTO;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * CWE and OWASP Top 10 (2021) tags for the findings that have a stable meaning, so that the "OWASP Top 10" filter
 * and the SARIF export can carry them. The tags come from a fixed table keyed by rule id and are labelled as
 * mapped by this platform: no scanner reported them and none is guessed from a finding's text. A rule that is not
 * in the table has no tags (empty lists), never an invented one. Dependency advisories are all tagged A06
 * (Vulnerable and Outdated Components) by analyzer, because an advisory is a known-vulnerable component by definition (they are told apart by the analyzer that raised them).
 */
public final class SecurityTaxonomy {

	/** OWASP Top 10 2021 categories, by code. */
	public static final Map<String, String> OWASP_2021 = Map.of("A01", "A01:2021-Broken Access Control", "A02",
			"A02:2021-Cryptographic Failures", "A03", "A03:2021-Injection", "A06",
			"A06:2021-Vulnerable and Outdated Components", "A07", "A07:2021-Identification and Authentication Failures",
			"A08", "A08:2021-Software and Data Integrity Failures", "A09",
			"A09:2021-Security Logging and Monitoring Failures");

	/** Dependency analyzers (maven-, npm-...) raise the security findings that are known-vulnerability advisories. */
	static final String ADVISORY_ANALYZER_SUFFIX = "dependency-analyzer";

	private static final Map<String, FindingTagsDTO> BY_RULE = new LinkedHashMap<>();

	static {
		rule("repointel.java.sql-injection-concatenation", "CWE-89", "A03");
		rule("repointel.java.unsafe-deserialization", "CWE-502", "A08");
		rule("repointel.java.weak-hash", "CWE-328", "A02");
		rule("repointel.java.weak-cipher", "CWE-327", "A02");
		rule("repointel.java.sensitive-logging", "CWE-532", "A09");
		rule("repointel.java.insecure-hostname-verifier", "CWE-297", "A07");
		rule("repointel.java.csrf-disabled", "CWE-352", "A01");
		rule("private-key", "CWE-321", "A02");
		for (String secret : List.of("aws-access-key-id", "aws-secret-access-key", "github-token",
				"github-fine-grained-token", "slack-token", "stripe-api-key", "google-api-key", "jwt",
				"generic-quoted-credential", "config-file-credential")) {
			rule(secret, "CWE-798", "A07");
		}
	}

	private SecurityTaxonomy() {
	}

	private static void rule(String ruleId, String cwe, String owaspCode) {
		BY_RULE.put(ruleId, new FindingTagsDTO(List.of(cwe), List.of(OWASP_2021.get(owaspCode))));
	}

	/** Tags of one finding; empty when the rule is not in the table. */
	public static FindingTagsDTO tagsFor(String ruleId, String analyzerId) {
		FindingTagsDTO tags = BY_RULE.get(ruleId);
		if (tags != null) {
			return tags;
		}
		if (isAdvisoryAnalyzer(analyzerId)) {
			return new FindingTagsDTO(List.of(), List.of(OWASP_2021.get("A06")));
		}
		return FindingTagsDTO.NONE;
	}

	/** Security findings of a dependency analyzer are advisories (the other analyzers' security findings are rules). */
	public static boolean isAdvisoryAnalyzer(String analyzerId) {
		return analyzerId != null && analyzerId.endsWith(ADVISORY_ANALYZER_SUFFIX);
	}

	/** Whether a code such as {@code A03} is one of the categories this platform can tag. */
	public static boolean isKnownOwaspCode(String code) {
		return code != null && OWASP_2021.containsKey(code.trim().toUpperCase(java.util.Locale.ROOT));
	}

	/** Rule ids carrying the OWASP category (not including advisories, which are selected by analyzer). */
	public static Set<String> ruleIdsFor(String owaspCode) {
		String label = OWASP_2021.get(owaspCode.trim().toUpperCase(java.util.Locale.ROOT));
		Set<String> ids = new TreeSet<>();
		BY_RULE.forEach((id, tags) -> {
			if (tags.owasp().contains(label)) {
				ids.add(id);
			}
		});
		return ids;
	}

	/** Whether advisories from the dependency lookup belong to the OWASP category. */
	public static boolean includesAdvisories(String owaspCode) {
		return "A06".equals(owaspCode.trim().toUpperCase(java.util.Locale.ROOT));
	}

}
