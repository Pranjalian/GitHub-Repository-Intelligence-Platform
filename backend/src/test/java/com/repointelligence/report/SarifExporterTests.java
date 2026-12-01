package com.repointelligence.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.repointelligence.common.model.AnalysisCategory;
import com.repointelligence.common.model.AnalysisMethod;
import com.repointelligence.common.model.Confidence;
import com.repointelligence.common.model.Severity;
import com.repointelligence.report.api.FindingDTO;
import com.repointelligence.report.api.FindingTagsDTO;
import com.repointelligence.report.application.SarifExporter;
import com.repointelligence.report.application.SecurityTaxonomy;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SarifExporterTests {

	private static FindingDTO finding(String rule, Severity severity, String file, Integer start, Integer end) {
		return new FindingDTO(UUID.randomUUID(), severity, Confidence.DETECTED, AnalysisCategory.SECURITY, "Title " + rule,
				null, file, start, end, ".", rule, "an-analyzer", AnalysisMethod.DETERMINISTIC_SCANNER, Map.of("secret", "TOPSECRET"),
				"https://github.com/o/r/blob/sha/x", "Fix it", "fp-" + rule, SecurityTaxonomy.tagsFor(rule, "an-analyzer"));
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> run(Map<String, Object> log) {
		return ((List<Map<String, Object>>) log.get("runs")).get(0);
	}

	@Test
	void severitiesMapToSarifLevelsAndASecuritySeverityScale() {
		assertThat(SarifExporter.level(Severity.CRITICAL)).isEqualTo("error");
		assertThat(SarifExporter.level(Severity.HIGH)).isEqualTo("error");
		assertThat(SarifExporter.level(Severity.MEDIUM)).isEqualTo("warning");
		assertThat(SarifExporter.level(Severity.LOW)).isEqualTo("note");
		assertThat(SarifExporter.level(Severity.INFO)).isEqualTo("note");
		assertThat(SarifExporter.securitySeverity(Severity.CRITICAL)).isEqualTo("9.5");
		assertThat(SarifExporter.securitySeverity(Severity.INFO)).isEqualTo("0.5");
	}

	@Test
	@SuppressWarnings("unchecked")
	void rulesAreDeduplicatedAndResultsPointAtThem() {
		var log = SarifExporter.toSarif(List.of(finding("jwt", Severity.HIGH, "a.txt", 3, 3),
				finding("jwt", Severity.HIGH, "b.txt", null, null), finding("weak-x", Severity.LOW, null, null, null)),
				"https://github.com/o/r", "abc", "1.0");

		var driver = (Map<String, Object>) ((Map<String, Object>) run(log).get("tool")).get("driver");
		assertThat((List<?>) driver.get("rules")).hasSize(2);
		var results = (List<Map<String, Object>>) run(log).get("results");
		assertThat(results).extracting(r -> r.get("ruleIndex")).containsExactly(0, 0, 1);
		// a finding with no file has no location; one without a line has a file but no region
		assertThat(results.get(2)).doesNotContainKey("locations");
		var physical = ((List<Map<String, Map<String, Object>>>) results.get(1).get("locations")).get(0).get("physicalLocation");
		assertThat(physical).doesNotContainKey("region");
		assertThat(results.get(0).get("partialFingerprints")).isEqualTo(Map.of("repointel/v1", "fp-jwt"));
	}

	@Test
	void evidenceIsNeverExported() {
		var log = SarifExporter.toSarif(List.of(finding("jwt", Severity.HIGH, "a.txt", 3, 3)), "u", "abc", "1.0");
		assertThat(log.toString()).doesNotContain("TOPSECRET");
	}

	@Test
	void theTaxonomyOnlyTagsWhatItKnowsAndNeverGuesses() {
		assertThat(SecurityTaxonomy.tagsFor("repointel.java.sql-injection-concatenation", "x").cwe()).containsExactly("CWE-89");
		assertThat(SecurityTaxonomy.tagsFor("some-unknown-rule", "x")).isSameAs(FindingTagsDTO.NONE);
		// an advisory raised by a dependency analyzer is A06, with no CWE invented
		var advisory = SecurityTaxonomy.tagsFor("GHSA-xxxx", "maven-dependency-analyzer");
		assertThat(advisory.owasp()).containsExactly("A06:2021-Vulnerable and Outdated Components");
		assertThat(advisory.cwe()).isEmpty();
		assertThat(SecurityTaxonomy.ruleIdsFor("A03")).containsExactly("repointel.java.sql-injection-concatenation");
		assertThat(SecurityTaxonomy.isKnownOwaspCode("a07")).isTrue();
		assertThat(SecurityTaxonomy.isKnownOwaspCode("A99")).isFalse();
	}

	private static FindingDTO quality(String rule, String title, String description) {
		return new FindingDTO(UUID.randomUUID(), Severity.MEDIUM, Confidence.LIKELY, AnalysisCategory.CODE_QUALITY, title, description,
				"src/A.java", 10, 10, ".", rule, "pmd", AnalysisMethod.PARSER, null, null, null, "fp-" + rule + title, FindingTagsDTO.NONE);
	}

	@Test
	@SuppressWarnings("unchecked")
	void securitySeverityIsOnTheSecurityRuleAtItsWorstFindingAndNeverOnQualityRules() {
		var log = SarifExporter.toSarif(List.of(finding("jwt", Severity.LOW, "a.txt", 1, 1), finding("jwt", Severity.CRITICAL, "b.txt", 2, 2),
				quality("MissingOverride", "T", "d")), "u", "abc", "1.0");

		var driver = (Map<String, Object>) ((Map<String, Object>) run(log).get("tool")).get("driver");
		var rules = (List<Map<String, Object>>) driver.get("rules");
		var jwt = (Map<String, Object>) rules.get(0).get("properties");
		assertThat(jwt.get("security-severity")).isEqualTo("9.5");
		assertThat((List<String>) jwt.get("tags")).startsWith("security");
		// a code-quality rule is not a security rule: no severity score, no empty tag list
		assertThat((Map<String, Object>) rules.get(1).get("properties")).doesNotContainKey("security-severity").doesNotContainKey("tags");
		// results carry no security-severity (GitHub only reads it from the rule)
		for (var result : (List<Map<String, Object>>) run(log).get("results")) {
			assertThat((Map<String, Object>) result.get("properties")).doesNotContainKey("security-severity");
		}
	}

	@Test
	@SuppressWarnings("unchecked")
	void aRuleIsNamedByItsIdNotByOneFindingsTitle() {
		var log = SarifExporter.toSarif(List.of(quality("MissingOverride", "The method 'findById' is missing an @Override.", "d")), "u", "abc", "1.0");
		var driver = (Map<String, Object>) ((Map<String, Object>) run(log).get("tool")).get("driver");
		var rule = ((List<Map<String, Object>>) driver.get("rules")).get(0);
		assertThat(rule.get("name")).isEqualTo("MissingOverride");
		assertThat(((Map<String, Object>) rule.get("shortDescription")).get("text")).isEqualTo("MissingOverride");
	}

	@Test
	@SuppressWarnings("unchecked")
	void aMessageHasNoDoublePeriodAndLocationsAreRelativeUrisWithoutAPercentBase() {
		var log = SarifExporter.toSarif(List.of(quality("R", "Missing an annotation.", "Annotating helps."), quality("R2", "No period", "Desc")),
				"u", "abc", "1.0");
		var results = (List<Map<String, Object>>) run(log).get("results");
		assertThat(((Map<String, Object>) results.get(0).get("message")).get("text")).isEqualTo("Missing an annotation. Annotating helps.");
		assertThat(((Map<String, Object>) results.get(1).get("message")).get("text")).isEqualTo("No period. Desc");
		var physical = ((List<Map<String, Map<String, Object>>>) results.get(0).get("locations")).get(0).get("physicalLocation");
		assertThat((Map<String, Object>) physical.get("artifactLocation")).containsOnlyKeys("uri");
	}

}
