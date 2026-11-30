package com.repointelligence.repository.application;

import com.repointelligence.common.exception.ConflictException;
import com.repointelligence.common.exception.ResourceNotFoundException;
import com.repointelligence.repository.infrastructure.storage.WorkspaceManager;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Erases everything the platform stored for one repository (the dashboard's Remove button). Nothing on GitHub
 * is touched.
 *
 * <p>
 * Almost everything is removed by the {@code ON DELETE CASCADE} chain that starts at {@code repository}
 * (snapshots, runs, findings, dependencies, symbols and edges, architecture and impact data, chunks, index
 * status, conversations and messages, investigations and their hash-chained steps). Three things are not
 * reachable by a foreign key and are removed explicitly, in the same transaction:
 * <ul>
 * <li>AI usage records (their foreign keys are {@code SET NULL}, which would keep the rows);</li>
 * <li>cached AI answers for the repository's commits (the cache is keyed by commit SHA, not by repository; a
 * fork that shares a commit only loses a cache entry, which is recomputed);</li>
 * <li>embeddings that no remaining chunk uses (they are content-addressed and shared between
 * repositories, so only orphans are removed).</li>
 * </ul>
 * The investigation ledger is erased with its investigation: each ledger is a hash chain inside one run, so
 * removing whole runs leaves no broken chain behind. The extracted workspaces on disk are removed after the
 * transaction commits.
 */
@Service
public class RepositoryDeletionService {

	private static final Logger log = LoggerFactory.getLogger(RepositoryDeletionService.class);

	private final JdbcTemplate jdbc;

	private final WorkspaceManager workspaces;

	public RepositoryDeletionService(JdbcTemplate jdbc, WorkspaceManager workspaces) {
		this.jdbc = jdbc;
		this.workspaces = workspaces;
	}

	@Transactional
	public void delete(UUID repositoryId) {
		// the row lock also keeps a concurrent submission from adding a snapshot while this runs
		List<String> name = jdbc.queryForList("SELECT owner || '/' || name FROM repository WHERE id = ? FOR UPDATE",
				String.class, repositoryId);
		if (name.isEmpty()) {
			throw new ResourceNotFoundException("Repository not found: " + repositoryId);
		}
		String running = runningWork(repositoryId);
		if (running != null) {
			throw new ConflictException("Cannot remove " + name.get(0) + " while " + running
					+ " is running. Cancel it or wait for it to finish, then try again.");
		}
		List<UUID> snapshotIds = jdbc.queryForList("SELECT id FROM repository_snapshot WHERE repository_id = ?",
				UUID.class, repositoryId);
		String[] commits = jdbc
			.queryForList("SELECT DISTINCT commit_sha FROM repository_snapshot WHERE repository_id = ?", String.class,
					repositoryId)
			.toArray(String[]::new);

		int usage = jdbc.update("DELETE FROM ai_usage_record WHERE repository_id = ?", repositoryId);
		int cache = commits.length == 0 ? 0
				: jdbc.update("DELETE FROM ai_cache WHERE commit_sha = ANY (?)",
						ps -> ps.setArray(1, ps.getConnection().createArrayOf("varchar", commits)));
		jdbc.update("DELETE FROM repository WHERE id = ?", repositoryId);
		int embeddings = jdbc.update("""
				DELETE FROM chunk_embedding e
				WHERE NOT EXISTS (SELECT 1 FROM code_chunk c WHERE c.content_hash = e.content_hash)
				""");
		log.info("Removed repository {} ({} snapshots, {} AI usage rows, {} cached answers, {} orphaned embeddings)",
				repositoryId, snapshotIds.size(), usage, cache, embeddings);

		afterCommit(() -> snapshotIds.forEach(this::deleteWorkspace));
	}

	/** A short description of work still running for the repository, or null when nothing is. */
	private String runningWork(UUID repositoryId) {
		if (count("""
				SELECT count(*) FROM analysis_run r JOIN repository_snapshot s ON s.id = r.snapshot_id
				WHERE s.repository_id = ? AND r.status IN ('QUEUED', 'INGESTING', 'ANALYZING')
				""", repositoryId) > 0) {
			return "an analysis";
		}
		if (count("SELECT count(*) FROM snapshot_index WHERE repository_id = ? AND status IN ('QUEUED', 'INDEXING')",
				repositoryId) > 0) {
			return "an index job";
		}
		if (count("SELECT count(*) FROM agent_run WHERE repository_id = ? AND status IN ('QUEUED', 'RUNNING')",
				repositoryId) > 0) {
			return "an investigation";
		}
		return null;
	}

	private long count(String sql, UUID repositoryId) {
		Long value = jdbc.queryForObject(sql, Long.class, repositoryId);
		return value == null ? 0 : value;
	}

	private void deleteWorkspace(UUID snapshotId) {
		try {
			// the manager deletes without following symbolic links and only below its configured root
			workspaces.delete(snapshotId);
		}
		catch (RuntimeException ex) {
			log.warn("Could not remove the workspace of snapshot {}: {}", snapshotId, ex.getClass().getSimpleName());
		}
	}

	private static void afterCommit(Runnable action) {
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
				@Override
				public void afterCommit() {
					action.run();
				}
			});
		}
		else {
			action.run();
		}
	}

}
