package com.repointelligence.rag.indexing;

import com.repointelligence.ai.provider.AIProperties;

/**
 * A rough upper bound for the embedding phase of an index job, so the UI can say how long to wait. It is the number
 * of provider requests for the chunks that still have no embedding (missing / batch size) times the configured
 * pause between requests plus a small allowance for the request itself. A rate-limit retry (a minute) can make it
 * longer.
 *
 * <p>Embeddings are stored under the chunk's content hash, so re-indexing unchanged code needs none: the estimate
 * is then 0, not the time to embed everything again.
 *
 * <p>Only given when embeddings can be made and a pause is configured (the hosted free-quota case, where the wait is
 * long and set by the interval). Without a pause the time depends on the provider and is not guessed.
 */
final class IndexTimeEstimate {

	/** Time the request itself takes, on top of the configured pause. */
	static final int REQUEST_ALLOWANCE_SECONDS = 2;

	private IndexTimeEstimate() {
	}

	/** The configured embedding model of the selected provider, or null when embeddings cannot be made. */
	static String configuredModel(AIProperties properties) {
		if (!properties.enabled()) {
			return null;
		}
		AIProperties.ProviderSettings provider = properties.provider(properties.embedding().provider());
		return provider == null || !provider.enabled() ? null : provider.embeddingModel();
	}

	/**
	 * @param chunkCount chunks of the snapshot, null while unknown
	 * @param alreadyEmbedded how many of them already have an embedding for the model in use
	 * @return seconds, 0 when nothing is missing, null when unknown or not applicable
	 */
	static Integer embeddingSeconds(AIProperties properties, Integer chunkCount, int alreadyEmbedded) {
		if (chunkCount == null || chunkCount <= 0 || configuredModel(properties) == null) {
			return null;
		}
		AIProperties.Embedding embedding = properties.embedding();
		long interval = embedding.batchInterval().toSeconds();
		if (interval <= 0) {
			return null;
		}
		long missing = Math.max(0, chunkCount - Math.max(0, alreadyEmbedded));
		if (missing == 0) {
			return 0;
		}
		long batches = (missing + embedding.batchSize() - 1L) / embedding.batchSize();
		long seconds = batches * (interval + REQUEST_ALLOWANCE_SECONDS);
		return (int) Math.min(seconds, Integer.MAX_VALUE);
	}

}
