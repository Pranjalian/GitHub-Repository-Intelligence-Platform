package com.repointelligence.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The tool-invocation and the wall-clock budgets (AI off, so nothing else can stop the run). */
class InvestigationToolBudgetE2eTests extends InvestigationE2eSupport {

	private static final String SHA = "c9".repeat(20);

	@DynamicPropertySource
	static void budgets(DynamicPropertyRegistry registry) {
		registry.add("agent.types.top-risks.max-ai-calls", () -> "6");
		registry.add("agent.types.top-risks.max-tokens", () -> "40000");
		registry.add("agent.types.top-risks.max-tool-invocations", () -> "4");
		registry.add("agent.types.top-risks.max-duration", () -> "PT5M");
		registry.add("agent.types.full-review.max-ai-calls", () -> "12");
		registry.add("agent.types.full-review.max-tokens", () -> "90000");
		registry.add("agent.types.full-review.max-tool-invocations", () -> "80");
		// effectively no time at all: the run must stop before its first tool call
		registry.add("agent.types.full-review.max-duration", () -> "PT0.001S");
	}

	@Test
	void theToolInvocationBudgetStopsTheRunAndKeepsAPartialReport() throws Exception {
		Analysis analysis = analyze("acme", "shop", SHA, fixture("spring-boot-architecture").build());

		String json = investigate(analysis, "TOP_RISKS");

		assertThat((String) JsonPath.read(json, "$.status")).isEqualTo("BUDGET_REACHED");
		assertThat((String) JsonPath.read(json, "$.budgetReason")).contains("Tool invocation cap reached");
		assertThat((Integer) JsonPath.read(json, "$.usage.toolInvocations")).isEqualTo(4);
		assertThat((Boolean) JsonPath.read(json, "$.partial")).isTrue();
		assertThat((String) JsonPath.read(json, "$.report.status")).isEqualTo("PARTIAL");
		// what could not run is listed as skipped with the reason, and the trail records it
		assertThat((List<String>) JsonPath.read(json, "$.report.specialists[*].status")).contains("SKIPPED");
		String export = audit(JsonPath.read(json, "$.id"));
		assertThat((List<String>) JsonPath.read(export, "$.steps[?(@.status=='SKIPPED')].toolId"))
			.anyMatch(t -> t.startsWith("specialist."));
		assertThat((Boolean) JsonPath.read(json, "$.chainVerified")).isTrue();
		// what ran before the cap is still reported
		assertThat((List<Object>) JsonPath.read(json, "$.report.priorities")).isNotEmpty();
	}

	@Test
	void theWallClockBudgetStopsTheRunBeforeItsFirstTool() throws Exception {
		Analysis analysis = analyze("acme", "shop", SHA, fixture("spring-boot-architecture").build());

		String json = investigate(analysis, "FULL_REVIEW");

		assertThat((String) JsonPath.read(json, "$.status")).isEqualTo("BUDGET_REACHED");
		assertThat((String) JsonPath.read(json, "$.budgetReason")).contains("Time limit reached");
		assertThat((Integer) JsonPath.read(json, "$.usage.toolInvocations")).isZero();
		assertThat((List<String>) JsonPath.read(json, "$.report.specialists[*].status")).containsOnly("SKIPPED");
		assertThat((Boolean) JsonPath.read(json, "$.chainVerified")).isTrue();
	}

}
