package com.repointelligence.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/**
 * Investigations with AI off (the default configuration): the deterministic prioritised summary, honest sections for
 * a repository the architecture analyzers do not support, and the 404 and 400 cases.
 */
class InvestigationNoAiE2eTests extends InvestigationE2eSupport {

	private static final String SHA = "f6".repeat(20);

	@Test
	void withoutAiTheReportIsADeterministicPrioritisedSummary() throws Exception {
		Analysis analysis = analyze("acme", "shop", SHA, fixture("spring-boot-architecture").build());

		String json = investigate(analysis, "FULL_REVIEW");

		assertThat((String) JsonPath.read(json, "$.status")).isEqualTo("COMPLETED");
		assertThat((Boolean) JsonPath.read(json, "$.partial")).isFalse();
		assertThat((List<String>) JsonPath.read(json, "$.report.specialists[*].role")).hasSize(8);
		assertThat((List<Object>) JsonPath.read(json, "$.report.priorities")).isNotEmpty();
		assertThat((List<String>) JsonPath.read(json, "$.report.priorities[*].evidence.ruleId")).contains("injection-cycle");
		// nothing is claimed to be written by a model
		assertThat((Integer) JsonPath.read(json, "$.usage.aiCalls")).isZero();
		assertThat((Integer) JsonPath.read(json, "$.report.executiveAbstract.aiStatements")).isZero();
		assertThat((List<String>) JsonPath.read(json, "$.report.executiveAbstract.statements[*].origin")).containsOnly("DETERMINISTIC");
		assertThat((Object) JsonPath.read(json, "$.report.priorities[0].aiNote")).isNull();
		assertThat((String) JsonPath.read(json, "$.report.ai.status")).isEqualTo("UNAVAILABLE");
		assertThat((String) JsonPath.read(json, "$.report.ai.reason")).contains("disabled");
		// AI being off is recorded once as a skipped step, not as a failure of the run
		String export = audit(JsonPath.read(json, "$.id"));
		assertThat((List<String>) JsonPath.read(export, "$.steps[?(@.engine=='AI')].status")).containsExactly("SKIPPED");
		assertThat((Boolean) JsonPath.read(json, "$.chainVerified")).isTrue();
		// the commands are text only, built from templates
		assertThat((List<String>) JsonPath.read(json, "$.report.nextSteps[*].command")).anyMatch(c -> c != null && c.startsWith("./mvnw"));
	}

	@Test
	void theSameCommitGivesTheSameRanking() throws Exception {
		Analysis analysis = analyze("acme", "shop", SHA, fixture("spring-boot-architecture").build());

		String first = investigate(analysis, "TOP_RISKS");
		String second = investigate(analysis, "TOP_RISKS");

		assertThat((List<Object>) JsonPath.read(second, "$.report.priorities[*].title"))
			.isEqualTo(JsonPath.read(first, "$.report.priorities[*].title"));
		assertThat((List<Object>) JsonPath.read(second, "$.report.priorities[*].score"))
			.isEqualTo(JsonPath.read(first, "$.report.priorities[*].score"));
	}

	@Test
	void aCategoryThatCouldNotBeAnalyzedIsNeverReportedAsZero() throws Exception {
		Analysis analysis = analyze("acme", "web", "b8".repeat(20), fixture("react-typescript").build());

		String json = investigate(analysis, "FULL_REVIEW");

		assertThat((String) JsonPath.read(json, "$.status")).isIn("COMPLETED", "BUDGET_REACHED");
		assertThat((List<String>) JsonPath.read(json, "$.report.specialists[?(@.role=='ARCHITECTURE')].status")).containsExactly("UNAVAILABLE");
		assertThat((List<String>) JsonPath.read(json, "$.report.specialists[?(@.role=='ARCHITECTURE')].limitations[*]")).isNotEmpty();
		assertThat((Object) JsonPath.read(json, "$.report.kpis.findingsByCategory.ARCHITECTURE")).isNull();
		assertThat((String) JsonPath.read(json, "$.report.kpis.coverage.status")).isEqualTo("UNAVAILABLE");
		assertThat((String) JsonPath.read(json, "$.report.kpis.vulnerabilities.status")).isNotEqualTo("CHECKED");
		// the impact specialist cannot work without a symbol graph and says so
		assertThat((List<String>) JsonPath.read(json, "$.report.specialists[?(@.role=='IMPACT')].status")).containsExactly("UNAVAILABLE");
	}

	@Test
	void badRequestsAreRefusedWithTheRightStatus() throws Exception {
		Analysis analysis = analyze("acme", "shop", SHA, fixture("spring-boot-architecture").build());

		mockMvc.perform(post("/api/v1/repositories/" + analysis.repositoryId() + "/snapshots/" + UUID.randomUUID() + "/investigations")
			.contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"TOP_RISKS\"}")).andExpect(status().isNotFound());
		mockMvc.perform(get("/api/v1/investigations/" + UUID.randomUUID())).andExpect(status().isNotFound());
		mockMvc.perform(get("/api/v1/investigations/" + UUID.randomUUID() + "/audit")).andExpect(status().isNotFound());
		mockMvc.perform(post(base(analysis) + "/investigations").contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"NOPE\"}"))
			.andExpect(status().isBadRequest());
		mockMvc.perform(post(base(analysis) + "/investigations").contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isBadRequest());
	}

}
