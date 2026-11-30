package com.repointelligence.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.repointelligence.support.RagE2eTestBase;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The facets endpoint lists what the index contains, so the Search page can offer real choices. */
class SearchFacetsE2eTests extends RagE2eTestBase {

	private String facets(Analysis analysis) throws Exception {
		return mockMvc.perform(get("/api/v1/repositories/" + analysis.repositoryId() + "/snapshots/"
				+ analysis.snapshotId() + "/search/facets")).andExpect(status().isOk()).andReturn().getResponse()
			.getContentAsString();
	}

	@Test
	void anIndexedSnapshotListsItsLanguagesModulesAndFileTypesWithCounts() throws Exception {
		Analysis analysis = analyze("acme", "shop", "a1".repeat(20), RagIndexE2eTests.shop().build());
		assertThat((Boolean) JsonPath.read(facets(analysis), "$.indexed")).as("before indexing").isFalse();

		indexAndWait(analysis);
		String json = facets(analysis);

		assertThat((Boolean) JsonPath.read(json, "$.indexed")).isTrue();
		List<String> languages = JsonPath.read(json, "$.languages[*].value");
		List<String> fileTypes = JsonPath.read(json, "$.fileTypes[*].value");
		assertThat(languages).contains("Java");
		assertThat(fileTypes).contains("SOURCE", "TEST");
		assertThat((List<String>) JsonPath.read(json, "$.modules[*].value")).isNotEmpty();
		// ordered by count, largest first, and every count is positive
		List<Number> counts = JsonPath.read(json, "$.languages[*].count");
		assertThat(counts).isSortedAccordingTo((a, b) -> Long.compare(b.longValue(), a.longValue()));
		assertThat(counts).allSatisfy(n -> assertThat(n.longValue()).isPositive());
	}

	@Test
	void aSnapshotOfAnotherRepositoryIsNotFound() throws Exception {
		Analysis analysis = analyze("acme", "shop", "a1".repeat(20), RagIndexE2eTests.shop().build());
		mockMvc.perform(get("/api/v1/repositories/" + java.util.UUID.randomUUID() + "/snapshots/"
				+ analysis.snapshotId() + "/search/facets")).andExpect(status().isNotFound());
	}

}
