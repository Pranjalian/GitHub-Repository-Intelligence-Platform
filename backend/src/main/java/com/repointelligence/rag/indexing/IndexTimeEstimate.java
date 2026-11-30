package com.repointelligence.rag.indexing;

import com.repointelligence.ai.provider.AIProperties;

/**
 * A rough upper bound for the embedding phase of an index job, so the UI can say how long to wait. It is
 * the number of provider requests (chunks / batch size) times the configured pause between requests plus a
 * small allowance for the request itself. Embeddings found by content hash are skipped by the job, so the
 * real time is often shorter, and a rate-limit retry (a minute) can make it longer.
 *
 * <p>Only given when embeddings can be made and a pause is configured (the hosted free-quota case, where the
 * wait is long and set by the interval). Without a pause the time depends on the provider and is not guessed.
 */
final class IndexTimeEstimate {

	/** Time the request itself takes, on top of the configured pause. */
	static final int REQUEST_ALLOWANCE_SECONDS = 2;

	private IndexTimeEstimate() {
	}

	static Integer embeddingSeconds(AIProperties properties, Integer chunkCount) {
		if (chunkCount == null || chunkCount <= 0 || !properties.enabled()) {
			return null;
		}
		AIProperties.Embedding embedding = properties.embedding();
		AIProperties.ProviderSettings provider = properties.provider(embedding.provider());
		if (provider == null || !provider.enabled() || provider.embeddingModel() == null) {
			return null;
		}
		long interval = embedding.batchInterval().toSeconds();
		if (interval <= 0) {
			return null;
		}
		long batches = (chunkCount + embedding.batchSize() - 1L) / embedding.batchSize();
		long seconds = batches * (interval + REQUEST_ALLOWANCE_SECONDS);
		return (int) Math.min(seconds, Integer.MAX_VALUE);
	}

}
