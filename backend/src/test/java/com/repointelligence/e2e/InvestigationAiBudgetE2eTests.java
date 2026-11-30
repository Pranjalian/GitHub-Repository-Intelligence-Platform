package com.repointelligence.e2e;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

/** The AI call cap and the token cap of an investigation, with a model that reports 960 tokens per call. */
class InvestigationAiBudgetE2eTests extends InvestigationE2eSupport {

	static final WireMockServer OLLAMA = new WireMockServer(options().dynamicPort());

	static {
		OLLAMA.start();
		Runtime.getRuntime().addShutdownHook(new Thread(OLLAMA::stop));
	}

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final String SHA = "aa".repeat(20);

	private static final String ANSWER = "{\"assessment\":\"Looks like this.\",\"concerns\":[],\"followUps\":[],"
			+ "\"evidenceRefs\":[\"E1\"],\"missingEvidence\":[]}";

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		registry.add("ai.enabled", () -> "true");
		registry.add("ai.default-provider", () -> "ollama");
		registry.add("ai.providers.ollama.enabled", () -> "true");
		registry.add("ai.providers.ollama.base-url", () -> "http://localhost:" + OLLAMA.port());
		registry.add("ai.providers.ollama.chat-model", () -> "test-model");
		registry.add("ai.providers.ollama.allowed-hosts", () -> "localhost");
		registry.add("ai.health-cache-ttl", () -> "PT0S");
		// two AI calls in total
		registry.add("agent.types.top-risks.max-ai-calls", () -> "2");
		registry.add("agent.types.top-risks.max-tokens", () -> "100000");
		registry.add("agent.types.top-risks.max-tool-invocations", () -> "40");
		registry.add("agent.types.top-risks.max-duration", () -> "PT5M");
		// room for one call (about 1,300 reserved, 960 used), not for a second
		registry.add("agent.types.full-review.max-ai-calls", () -> "12");
		registry.add("agent.types.full-review.max-tokens", () -> "2200");
		registry.add("agent.types.full-review.max-tool-invocations", () -> "80");
		registry.add("agent.types.full-review.max-duration", () -> "PT10M");
	}

	@BeforeEach
	void stubModel() {
		OLLAMA.resetAll();
		OLLAMA.stubFor(get("/api/tags").willReturn(okJson("{\"models\":[{\"name\":\"test-model:latest\"}]}")));
		OLLAMA.stubFor(WireMock.post("/api/chat").willReturn(okJson(JSON.writeValueAsString(Map.of("model", "test-model",
				"message", Map.of("role", "assistant", "content", ANSWER), "done", true, "prompt_eval_count", 900,
				"eval_count", 60)))));
	}

	@AfterEach
	void clean() {
		jdbc.update("DELETE FROM ai_usage_record");
		jdbc.update("DELETE FROM ai_cache");
	}

	@Test
	void theAiCallCapIsEnforcedAndTheRunKeepsItsDeterministicReport() throws Exception {
		Analysis analysis = analyze("acme", "shop", SHA, fixture("spring-boot-architecture").build());

		String json = investigate(analysis, "TOP_RISKS");

		assertThat((Integer) JsonPath.read(json, "$.usage.aiCalls")).isEqualTo(2);
		assertThat((String) JsonPath.read(json, "$.status")).isEqualTo("BUDGET_REACHED");
		assertThat((String) JsonPath.read(json, "$.budgetReason")).contains("AI call cap reached");
		assertThat((Boolean) JsonPath.read(json, "$.partial")).isTrue();
		assertThat((List<Object>) JsonPath.read(json, "$.report.priorities")).isNotEmpty();
		assertThat((List<String>) JsonPath.read(json, "$.report.specialists[*].status")).doesNotContain("SKIPPED");
		OLLAMA.verify(2, postRequestedFor(urlEqualTo("/api/chat")));
		String export = audit(JsonPath.read(json, "$.id"));
		assertThat((List<String>) JsonPath.read(export, "$.steps[?(@.engine=='AI')].status")).contains("SKIPPED");
		assertThat((Boolean) JsonPath.read(json, "$.chainVerified")).isTrue();
	}

	@Test
	void theTokenCapStopsFurtherAiCallsBeforeTheyAreMade() throws Exception {
		Analysis analysis = analyze("acme", "shop", SHA, fixture("spring-boot-architecture").build());

		String json = investigate(analysis, "FULL_REVIEW");

		assertThat((Integer) JsonPath.read(json, "$.usage.aiCalls")).isEqualTo(1);
		assertThat((Integer) JsonPath.read(json, "$.usage.tokensUsed")).isEqualTo(960).isLessThanOrEqualTo(2200);
		assertThat((String) JsonPath.read(json, "$.status")).isEqualTo("BUDGET_REACHED");
		assertThat((String) JsonPath.read(json, "$.budgetReason")).contains("token cap reached");
		OLLAMA.verify(1, postRequestedFor(urlEqualTo("/api/chat")));
		assertThat((Integer) JsonPath.read(json, "$.budgets.maxTokens")).isEqualTo(2200);
	}

	private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder okJson(String body) {
		return aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody(body);
	}

}
