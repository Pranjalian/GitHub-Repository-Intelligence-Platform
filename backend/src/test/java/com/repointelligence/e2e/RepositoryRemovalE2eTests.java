package com.repointelligence.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.repointelligence.support.RagE2eTestBase;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Removing a repository (the dashboard's Remove button) erases everything stored for it, and only for it.
 * The proof is a row count of every table: after repository A is analysed, indexed and given AI rows,
 * conversations, an investigation and a workspace on disk, removing A must bring every table back to exactly
 * what it held when only repository B existed. A table added by a later migration is counted automatically.
 */
class RepositoryRemovalE2eTests extends RagE2eTestBase {

	static final String SHA_A = "a1".repeat(20);

	static final String SHA_B = "b2".repeat(20);

	/** Row count per table, so that a table added later is covered without touching this test. */
	private Map<String, Long> counts() {
		Map<String, Long> result = new TreeMap<>();
		for (String table : jdbc.queryForList("""
				SELECT table_name FROM information_schema.tables
				WHERE table_schema = current_schema() AND table_type = 'BASE TABLE'
				  AND table_name <> 'flyway_schema_history'
				""", String.class)) {
			result.put(table, jdbc.queryForObject("SELECT count(*) FROM \"" + table + "\"", Long.class));
		}
		return result;
	}

	@Test
	void removingARepositoryErasesEverythingStoredForItAndNothingElse() throws Exception {
		Analysis other = analyze("acme", "other", SHA_B, fixture("spring-boot-architecture").build());
		indexAndWait(other);
		Map<String, Long> baseline = counts();
		assertThat(baseline.get("code_chunk")).isPositive();
		assertThat(baseline.get("chunk_embedding")).isPositive();

		Analysis shop = analyze("acme", "shop", SHA_A, RagIndexE2eTests.shop().build());
		indexAndWait(shop);
		seedExtraRows(shop);
		Path workspace = Files.createDirectories(WORKSPACE_ROOT.resolve(shop.snapshotId()).resolve("src"));
		Files.writeString(workspace.resolve("Leftover.java"), "class Leftover {}");
		assertThat(counts()).as("repository A really added data").isNotEqualTo(baseline);
		assertThat(counts().get("conversation_message")).isPositive();
		assertThat(counts().get("agent_step")).isPositive();
		assertThat(counts().get("ai_usage_record")).isPositive();
		assertThat(counts().get("ai_cache")).isPositive();

		mockMvc.perform(delete("/api/v1/repositories/" + shop.repositoryId())).andExpect(status().isNoContent());

		assertThat(counts()).as("every table is back to the state with only repository B").isEqualTo(baseline);
		assertThat(WORKSPACE_ROOT.resolve(shop.snapshotId())).doesNotExist();
		mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
			.get("/api/v1/repositories/" + shop.repositoryId())).andExpect(status().isNotFound());
		// repository B is untouched and still answers
		mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
			.get("/api/v1/repositories/" + other.repositoryId())).andExpect(status().isOk());
		mockMvc.perform(delete("/api/v1/repositories/" + shop.repositoryId())).andExpect(status().isNotFound());
	}

	@Test
	void anEmbeddingStillUsedByAnotherRepositoryIsKept() throws Exception {
		// the same fixture twice: every chunk text, and so every embedding, is shared between the two
		Analysis first = analyze("acme", "one", SHA_A, fixture("spring-boot-architecture").build());
		indexAndWait(first);
		Analysis second = analyze("acme", "two", SHA_B, fixture("spring-boot-architecture").build());
		indexAndWait(second);
		long embeddings = counts().get("chunk_embedding");

		mockMvc.perform(delete("/api/v1/repositories/" + first.repositoryId())).andExpect(status().isNoContent());

		assertThat(counts().get("chunk_embedding")).isEqualTo(embeddings);
		assertThat(counts().get("code_chunk")).isPositive();
	}

	@Test
	void aRepositoryWithRunningWorkCannotBeRemoved() throws Exception {
		Analysis shop = analyze("acme", "shop", SHA_A, RagIndexE2eTests.shop().build());
		jdbc.update("UPDATE analysis_run SET status = 'ANALYZING' WHERE id = ?::uuid", shop.runId());

		mockMvc.perform(delete("/api/v1/repositories/" + shop.repositoryId()))
			.andExpect(status().isConflict());

		assertThat(jdbc.queryForObject("SELECT count(*) FROM repository WHERE id = ?::uuid", Long.class,
				shop.repositoryId())).isEqualTo(1);
		jdbc.update("UPDATE analysis_run SET status = 'COMPLETED' WHERE id = ?::uuid", shop.runId());
		mockMvc.perform(delete("/api/v1/repositories/" + shop.repositoryId())).andExpect(status().isNoContent());
	}

	/** Rows the analysis does not create here: AI usage and cache, a conversation, and an investigation. */
	private void seedExtraRows(Analysis analysis) {
		jdbc.update("""
				INSERT INTO ai_usage_record (provider, feature, prompt_version, repository_id, snapshot_id, run_id, status, usage_source)
				VALUES ('ollama', 'explain-class', 'v1', ?::uuid, ?::uuid, ?::uuid, 'OK', 'ESTIMATED')
				""", analysis.repositoryId(), analysis.snapshotId(), analysis.runId());
		jdbc.update("""
				INSERT INTO ai_cache (cache_key, provider, prompt_version, feature, commit_sha, content, expires_at)
				VALUES (?, 'ollama', 'v1', 'explain-class', ?, 'cached', now() + interval '1 day')
				""", "k".repeat(64), SHA_A);
		UUID conversation = UUID.randomUUID();
		jdbc.update("INSERT INTO conversation (id, repository_id, snapshot_id, title) VALUES (?, ?::uuid, ?::uuid, 'q')",
				conversation, analysis.repositoryId(), analysis.snapshotId());
		jdbc.update("INSERT INTO conversation_message (conversation_id, seq, role, content) VALUES (?, 1, 'USER', 'q')",
				conversation);
		UUID investigation = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO agent_run (id, repository_id, snapshot_id, analysis_run_id, type, status, requested_at,
				    hosted_permitted, max_ai_calls, max_tokens, max_tool_invocations, max_duration_ms)
				VALUES (?, ?::uuid, ?::uuid, ?::uuid, 'TOP_RISKS', 'COMPLETED', now(), false, 1, 1, 1, 1)
				""", investigation, analysis.repositoryId(), analysis.snapshotId(), analysis.runId());
		jdbc.update("""
				INSERT INTO agent_step (run_id, ordinal, role, tool_id, engine, status, started_at, duration_ms,
				    inputs_json, output_json, evidence_json, warnings_json, prev_hash, record_hash)
				VALUES (?, 1, 'REPOSITORY', 't', 'DETERMINISTIC', 'SUCCESS', now(), 1, '{}', '{}', '[]', '[]', ?, ?)
				""", investigation, "0".repeat(64), "1".repeat(64));
	}

}
