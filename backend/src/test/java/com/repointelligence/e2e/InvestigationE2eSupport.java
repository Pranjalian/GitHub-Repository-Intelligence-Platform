package com.repointelligence.e2e;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import com.repointelligence.support.E2eTestBase;
import java.util.List;
import org.springframework.http.MediaType;

/** Start, poll and read investigations through the HTTP API. */
abstract class InvestigationE2eSupport extends E2eTestBase {

	protected static final List<String> TERMINAL = List.of("COMPLETED", "BUDGET_REACHED", "FAILED", "CANCELLED");

	protected String start(Analysis analysis, String type) throws Exception {
		String body = mockMvc
			.perform(post(base(analysis) + "/investigations").contentType(MediaType.APPLICATION_JSON)
				.content("{\"type\":\"" + type + "\"}"))
			.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isAccepted())
			.andReturn()
			.getResponse()
			.getContentAsString();
		return JsonPath.read(body, "$.id");
	}

	protected String investigate(Analysis analysis, String type) throws Exception {
		return await(start(analysis, type));
	}

	protected String await(String id) throws Exception {
		long deadline = System.currentTimeMillis() + 90_000;
		while (System.currentTimeMillis() < deadline) {
			String json = getJson("/api/v1/investigations/" + id);
			if (TERMINAL.contains(JsonPath.<String>read(json, "$.status"))) {
				return json;
			}
			Thread.sleep(50);
		}
		throw new AssertionError("investigation " + id + " did not finish in time");
	}

	protected String audit(String id) throws Exception {
		return mockMvc.perform(get("/api/v1/investigations/" + id + "/audit?format=json")).andReturn().getResponse()
			.getContentAsString();
	}

}
