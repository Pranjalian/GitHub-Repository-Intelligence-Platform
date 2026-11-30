package com.repointelligence.analysis.generic;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SemgrepRuleIdTests {

	@Test
	void semgrepsFilePathPrefixIsCutOffSoTheIdIsTheRulesOwnName() {
		assertThat(SemgrepSecurityAnalyzer.ruleId("tmp.semgrep-rules-123.repointel.java.weak-hash")).isEqualTo("repointel.java.weak-hash");
		assertThat(SemgrepSecurityAnalyzer.ruleId("C.Users.x.rules.repointel.java.csrf-disabled")).isEqualTo("repointel.java.csrf-disabled");
	}

	@Test
	void anIdWithoutAPrefixOrWithoutOurMarkerIsKeptAsIs() {
		assertThat(SemgrepSecurityAnalyzer.ruleId("repointel.java.weak-hash")).isEqualTo("repointel.java.weak-hash");
		assertThat(SemgrepSecurityAnalyzer.ruleId("semgrep")).isEqualTo("semgrep");
		assertThat(SemgrepSecurityAnalyzer.ruleId("some.other.rule")).isEqualTo("some.other.rule");
	}

}
