package com.repointelligence.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.repointelligence.support.E2eTestBase;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

/** The live log: what a run published is streamed as SSE, replayable from any id, and never holds secrets. */
class RunEventStreamE2eTests extends E2eTestBase {

	private String stream(String runId, String query) throws Exception {
		MvcResult result = mockMvc.perform(get("/api/v1/analysis-runs/" + runId + "/events" + query)
			.accept(MediaType.TEXT_EVENT_STREAM)).andExpect(request().asyncStarted()).andReturn();
		long deadline = System.currentTimeMillis() + 10_000;
		while (System.currentTimeMillis() < deadline && !result.getResponse().getContentAsString().contains("Analysis finished")) {
			Thread.sleep(50);
		}
		return result.getResponse().getContentAsString();
	}

	@Test
	void aFinishedRunReplaysItsPhasesAndEveryAnalyzerThenEnds() throws Exception {
		Analysis a = analyze("acme", "shop", "a1".repeat(20), RagIndexE2eTests.shop().build());

		String body = stream(a.runId(), "");

		assertThat(body).contains("event:run-event").contains("id:1");
		assertThat(body).contains("Analysis started").contains("Ingested ").contains("Detected ")
			.contains("analyzers will run").contains("Analysis finished: ");
		// one line per planned analyzer, with counts and no raw output
		assertThat(body).contains("\"kind\":\"ANALYZER\"").contains("\"counts\"");
		// the secrets in the repository never reach the log
		assertThat(body).doesNotContain(RagIndexE2eTests.AWS_KEY).doesNotContain(RagIndexE2eTests.PASSWORD)
			.doesNotContain(RagIndexE2eTests.PEM_BODY);
		// ids are the sequence numbers, in order
		var ids = body.lines().filter(l -> l.startsWith("id:")).map(l -> Long.parseLong(l.substring(3).trim())).toList();
		assertThat(ids).isSorted().isNotEmpty();
	}

	@Test
	void aReconnectWithAnIdReplaysOnlyWhatWasMissed() throws Exception {
		Analysis a = analyze("acme", "shop", "a1".repeat(20), RagIndexE2eTests.shop().build());
		var all = stream(a.runId(), "").lines().filter(l -> l.startsWith("id:")).map(l -> Long.parseLong(l.substring(3).trim()))
			.toList();
		long last = all.get(all.size() - 1);

		String tail = stream(a.runId(), "?after=" + (last - 1));

		assertThat(tail.lines().filter(l -> l.startsWith("id:")).toList()).containsExactly("id:" + last);
		assertThat(tail).contains("Analysis finished: ");
	}

	@Test
	void aRunWithNoRecordedLogEndsWithAFinishedMarkerInsteadOfHanging() throws Exception {
		Analysis a = analyze("acme", "shop", "a1".repeat(20), RagIndexE2eTests.shop().build());
		// a different process (a restart) would have no events: simulate with a run this log has never seen
		String runId = jdbc.queryForObject("""
				INSERT INTO analysis_run (snapshot_id, status, force_rescan, requested_at, completed_at)
				VALUES (?::uuid, 'COMPLETED', false, now(), now()) RETURNING id::text
				""", String.class, a.snapshotId());

		String body = stream(runId, "");

		assertThat(body).contains("no live log was recorded for this run");
	}

	@Test
	void anUnknownRunIsNotFound() throws Exception {
		mockMvc.perform(get("/api/v1/analysis-runs/" + UUID.randomUUID() + "/events").accept(MediaType.TEXT_EVENT_STREAM))
			.andExpect(status().isNotFound());
	}

}
