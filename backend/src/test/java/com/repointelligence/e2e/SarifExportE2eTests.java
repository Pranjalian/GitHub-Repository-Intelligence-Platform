package com.repointelligence.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.repointelligence.support.E2eTestBase;
import java.util.List;
import org.junit.jupiter.api.Test;

/** SARIF export and the OWASP filter, on a repository with committed secrets (the secret scanner's findings). */
class SarifExportE2eTests extends E2eTestBase {

	static final String SHA = "a1".repeat(20);

	private String export(Analysis a, String query) throws Exception {
		return mockMvc.perform(get(base(a) + "/findings/export" + query)).andExpect(status().isOk()).andReturn()
			.getResponse().getContentAsString();
	}

	@Test
	void findingsAreExportedAsSarifWithCweAndOwaspTagsAndNoSecretValues() throws Exception {
		Analysis a = analyze("acme", "shop", SHA, RagIndexE2eTests.shop().build());

		var response = mockMvc.perform(get(base(a) + "/findings/export"))
			.andExpect(status().isOk())
			.andExpect(header().string("Content-Type", "application/sarif+json"))
			.andExpect(header().string("Content-Disposition", "attachment; filename=\"acme-shop-a1a1a1a.sarif\""))
			.andReturn()
			.getResponse();
		String sarif = response.getContentAsString();

		assertThat((String) JsonPath.read(sarif, "$.version")).isEqualTo("2.1.0");
		assertThat((String) JsonPath.read(sarif, "$.runs[0].tool.driver.name")).isEqualTo("Repository Intelligence Platform");
		assertThat((String) JsonPath.read(sarif, "$.runs[0].versionControlProvenance[0].revisionId")).isEqualTo(SHA);
		List<String> ruleIds = JsonPath.read(sarif, "$.runs[0].results[*].ruleId");
		assertThat(ruleIds).contains("aws-access-key-id");
		assertThat(response.getHeader("X-Finding-Count")).isEqualTo(String.valueOf(ruleIds.size()));
		List<String> tags = JsonPath.read(sarif, "$.runs[0].results[?(@.ruleId=='aws-access-key-id')].properties.tags[*]");
		assertThat(tags).contains("external/cwe/cwe-798", "A07:2021-Identification and Authentication Failures");
		// every result points at a file (and line) of the repository at that commit
		List<String> uris = JsonPath.read(sarif,
				"$.runs[0].results[?(@.ruleId=='aws-access-key-id')].locations[0].physicalLocation.artifactLocation.uri");
		assertThat(uris).isNotEmpty().allSatisfy(uri -> assertThat(uri).doesNotStartWith("/"));
		// the rules table lines up with ruleIndex
		int index = ((List<Integer>) JsonPath.read(sarif, "$.runs[0].results[?(@.ruleId=='aws-access-key-id')].ruleIndex")).get(0);
		assertThat((String) JsonPath.read(sarif, "$.runs[0].tool.driver.rules[" + index + "].id")).isEqualTo("aws-access-key-id");
		// no raw secret value, and no evidence excerpts, ever reach the file
		assertThat(sarif).doesNotContain(RagIndexE2eTests.AWS_KEY).doesNotContain(RagIndexE2eTests.PASSWORD)
			.doesNotContain(RagIndexE2eTests.PEM_BODY);
	}

	@Test
	void theOwaspFilterSelectsMappedRulesInTheListAndInTheExport() throws Exception {
		Analysis a = analyze("acme", "shop", SHA, RagIndexE2eTests.shop().build());

		String listed = getJson(base(a) + "/findings?owasp=A07&size=100");
		List<String> listedRules = JsonPath.read(listed, "$.items[*].ruleId");
		assertThat(listedRules).isNotEmpty().contains("aws-access-key-id");
		List<List<String>> owasp = JsonPath.read(listed, "$.items[*].tags.owasp");
		assertThat(owasp).allSatisfy(l -> assertThat(l).contains("A07:2021-Identification and Authentication Failures"));
		assertThat(listedRules).doesNotContain("private-key");

		List<String> exported = JsonPath.read(export(a, "?owasp=A07"), "$.runs[0].results[*].ruleId");
		assertThat(exported).containsExactlyInAnyOrderElementsOf(listedRules);
		// A03 (injection) has no finding here: the filter returns nothing rather than everything
		assertThat((List<?>) JsonPath.read(getJson(base(a) + "/findings?owasp=A03"), "$.items")).isEmpty();
		assertThat((List<?>) JsonPath.read(export(a, "?owasp=A03"), "$.runs[0].results")).isEmpty();
	}

	@Test
	void anUnknownOwaspCodeOrFormatIsRejected() throws Exception {
		Analysis a = analyze("acme", "shop", SHA, RagIndexE2eTests.shop().build());
		mockMvc.perform(get(base(a) + "/findings?owasp=A99")).andExpect(status().isBadRequest());
		mockMvc.perform(get(base(a) + "/findings/export?format=csv")).andExpect(status().isBadRequest());
	}

	@Test
	void theNewCategoriesFilterAndTagFindingsEvenWhenTheStoredRuleIdCarriesSemgrepsPathPrefix() throws Exception {
		Analysis a = analyze("acme", "shop", SHA, RagIndexE2eTests.shop().build());
		for (String rule : new String[] { "tmp.rules.repointel.java.cors-allow-all-origins", "repointel.java.ssrf-request-parameter",
				"repointel.java.stack-trace-printed" }) {
			jdbc.update("""
					INSERT INTO analysis_finding (snapshot_id, run_id, analyzer_id, category, rule_id, severity, confidence, title,
					    analysis_method, fingerprint)
					VALUES (?::uuid, ?::uuid, 'semgrep-security-analyzer', 'SECURITY', ?, 'MEDIUM', 'LIKELY', 'x', 'DETERMINISTIC_SCANNER', ?)
					""", a.snapshotId(), a.runId(), rule, "fp-" + rule);
		}

		for (String[] expected : new String[][] { { "A05", "CWE-942" }, { "A10", "CWE-918" }, { "A04", "CWE-209" } }) {
			String listed = getJson(base(a) + "/findings?owasp=" + expected[0] + "&size=100");
			List<List<String>> cwe = JsonPath.read(listed, "$.items[*].tags.cwe");
			assertThat(cwe).as(expected[0]).hasSize(1);
			assertThat(cwe.get(0)).containsExactly(expected[1]);
		}
	}

}
