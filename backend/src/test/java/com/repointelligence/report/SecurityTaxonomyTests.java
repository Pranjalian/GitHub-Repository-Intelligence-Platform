package com.repointelligence.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.repointelligence.report.application.SecurityTaxonomy;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/** The CWE/OWASP table and the vendored rules must stay in step: a new rule without tags is a test failure. */
class SecurityTaxonomyTests {

	private static final Pattern RULE_ID = Pattern.compile("^ *- id: *([^ ]+) *$", Pattern.MULTILINE);

	private static List<String> ruleIds(String resource) throws IOException {
		try (InputStream in = new ClassPathResource(resource).getInputStream()) {
			Matcher matcher = RULE_ID.matcher(new String(in.readAllBytes(), StandardCharsets.UTF_8));
			return matcher.results().map(m -> m.group(1)).toList();
		}
	}

	@Test
	void everyVendoredSemgrepRuleAndSecretRuleHasCweAndOwaspTags() throws IOException {
		List<String> semgrep = ruleIds("semgrep-rules/java/repointel-java.yml");
		List<String> secrets = ruleIds("rules/secrets.yml");
		assertThat(semgrep).isNotEmpty().allSatisfy(id -> assertThat(SecurityTaxonomy.tagsFor(id, "semgrep-security-analyzer").cwe())
			.as("CWE tag of Semgrep rule " + id).isNotEmpty());
		assertThat(secrets).isNotEmpty().allSatisfy(id -> assertThat(SecurityTaxonomy.tagsFor(id, "generic-secret-scan-analyzer").owasp())
			.as("OWASP tag of secret rule " + id).isNotEmpty());
	}

	@Test
	void everyMappedRuleExistsInAVendoredRuleFile() throws IOException {
		List<String> all = new java.util.ArrayList<>(ruleIds("semgrep-rules/java/repointel-java.yml"));
		all.addAll(ruleIds("rules/secrets.yml"));
		assertThat(SecurityTaxonomy.knownRuleIds()).as("a mapping for a rule that no longer exists").allSatisfy(id -> assertThat(all).contains(id));
	}

	@Test
	void allTenOwaspCategoriesAreOfferedAndEachHasARuleOrAdvisorySource() {
		assertThat(SecurityTaxonomy.OWASP_2021).hasSize(10);
		for (String code : SecurityTaxonomy.OWASP_2021.keySet()) {
			boolean hasRules = !SecurityTaxonomy.ruleIdsFor(code).isEmpty();
			assertThat(hasRules || SecurityTaxonomy.includesAdvisories(code)).as(code + " has no rule behind it").isTrue();
		}
	}

	@Test
	void theNewCategoriesCarryTheExpectedCwe() {
		assertThat(SecurityTaxonomy.tagsFor("repointel.java.cors-allow-all-origins", "x").cwe()).containsExactly("CWE-942");
		assertThat(SecurityTaxonomy.tagsFor("repointel.java.ssrf-request-parameter", "x").owasp())
			.containsExactly("A10:2021-Server-Side Request Forgery");
		assertThat(SecurityTaxonomy.tagsFor("repointel.java.stack-trace-printed", "x").owasp())
			.containsExactly("A04:2021-Insecure Design");
		assertThat(SecurityTaxonomy.ruleIdsFor("A05")).containsExactlyInAnyOrder("repointel.java.cors-allow-all-origins",
				"repointel.java.cookie-not-http-only", "repointel.java.cookie-not-secure");
	}

	@Test
	void aRuleIdStoredWithSemgrepsFilePathPrefixStillGetsItsTags() {
		var tags = SecurityTaxonomy.tagsFor("tmp.repointel-rules.repointel.java.sql-injection-concatenation", "semgrep-security-analyzer");
		assertThat(tags.cwe()).containsExactly("CWE-89");
	}

}
