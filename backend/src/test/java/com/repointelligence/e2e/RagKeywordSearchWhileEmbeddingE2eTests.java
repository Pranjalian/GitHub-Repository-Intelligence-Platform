package com.repointelligence.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import com.repointelligence.support.RagE2eTestBase;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/**
 * Text (keyword) search needs the stored chunks, not the embeddings that are made afterwards. While a job is in its
 * embedding phase (chunks stored, status still INDEXING) Text search is answered; Ask still waits for the complete
 * index. The embedding phase is simulated by putting a finished index back to INDEXING.
 */
class RagKeywordSearchWhileEmbeddingE2eTests extends RagE2eTestBase {

	private static final String SHA = "d1".repeat(20);

	/** A class with a word that only this file contains, so a keyword search has something to find. */
	private static final String MARKER = """
			package com.example.shop.support;

			/** quokkamarker lives here. */
			public class Marker {

				public String quokkamarker() {
					return "quokkamarker";
				}

			}
			""";

	private void putBackToIndexing(Analysis analysis, boolean chunksReady) {
		jdbc.update("UPDATE snapshot_index SET status = 'INDEXING', chunks_ready = ?, completed_at = NULL "
				+ "WHERE snapshot_id = ?::uuid", chunksReady, analysis.snapshotId());
	}

	@Test
	void textSearchWorksOnceTheChunksAreStoredAndOnlyAskWaitsForTheEmbeddings() throws Exception {
		Analysis analysis = analyze("acme", "shop", SHA, fixture("spring-boot-architecture")
			.file("src/main/java/com/example/shop/support/Marker.java", MARKER)
			.build());
		indexAndWait(analysis);
		putBackToIndexing(analysis, true);

		String status = getJson(base(analysis) + "/index");
		assertThat((String) JsonPath.read(status, "$.status")).isEqualTo("INDEXING");
		assertThat((Boolean) JsonPath.read(status, "$.keywordSearchReady")).isTrue();

		String text = getJson(base(analysis) + "/search?q=quokkamarker");
		assertThat((String) JsonPath.read(text, "$.status")).as(text).isEqualTo("OK");
		assertThat((List<?>) JsonPath.read(text, "$.results")).isNotEmpty();

		// Ask needs the complete index: it still says the snapshot is not indexed
		String answer = mockMvc
			.perform(post(base(analysis) + "/questions").contentType(MediaType.APPLICATION_JSON)
				.content("{\"question\": \"Where is the owner form validated?\"}"))
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertThat((String) JsonPath.read(answer, "$.status")).isEqualTo("NOT_INDEXED");
	}

	@Test
	void textSearchWaitsUntilTheJobHasStoredItsChunksAndSaysWhy() throws Exception {
		Analysis analysis = analyze("acme", "shop", SHA, fixture("spring-boot-architecture").build());
		indexAndWait(analysis);
		putBackToIndexing(analysis, false);

		String status = getJson(base(analysis) + "/index");
		assertThat((Boolean) JsonPath.read(status, "$.keywordSearchReady")).isFalse();

		String text = getJson(base(analysis) + "/search?q=Owner");
		assertThat((String) JsonPath.read(text, "$.status")).isEqualTo("NOT_INDEXED");
		assertThat((String) JsonPath.read(text, "$.reason")).contains("split the files into chunks");
		assertThat((List<?>) JsonPath.read(text, "$.results")).isEmpty();
	}

	@Test
	void aCompletedIndexIsKeywordSearchableByItsStatus() throws Exception {
		Analysis analysis = analyze("acme", "shop", SHA, fixture("spring-boot-architecture").build());

		String index = indexAndWait(analysis);

		assertThat((Boolean) JsonPath.read(index, "$.keywordSearchReady")).isTrue();
		// a snapshot that was never indexed is not
		Analysis other = analyze("acme", "other", "d2".repeat(20), fixture("spring-boot-architecture").build());
		assertThat((Boolean) JsonPath.read(getJson(base(other) + "/index"), "$.keywordSearchReady")).isFalse();
	}

	@Test
	void symbolSearchOnARepositoryWithoutASymbolGraphSaysWhyAndWhenTextSearchOpens() throws Exception {
		Analysis analysis = analyze("acme", "web", "d3".repeat(20), fixture("react-typescript").build());
		// never indexed: no symbol graph (not Java) and no index
		String notIndexed = getJson(base(analysis) + "/search?type=symbol&q=App");
		assertThat((String) JsonPath.read(notIndexed, "$.status")).isEqualTo("NOT_SUPPORTED");
		String reason = JsonPath.read(notIndexed, "$.reason");
		assertThat(reason).startsWith("Symbol search only covers Java and Spring code").contains("Index this snapshot")
			.doesNotContain("is not indexed");

		// while a job is still splitting the files: the reason says Text search opens as soon as it has
		indexAndWait(analysis);
		putBackToIndexing(analysis, false);
		String inFlight = getJson(base(analysis) + "/search?type=symbol&q=App");
		assertThat((String) JsonPath.read(inFlight, "$.reason")).contains("Text search opens as soon as indexing has split");
	}

}
