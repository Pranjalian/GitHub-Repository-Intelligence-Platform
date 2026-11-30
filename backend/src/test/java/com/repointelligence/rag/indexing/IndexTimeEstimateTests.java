package com.repointelligence.rag.indexing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.repointelligence.ai.provider.AIProperties;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class IndexTimeEstimateTests {

	private static AIProperties properties(boolean enabled, boolean providerEnabled, String embeddingModel,
			Duration interval, int batchSize) {
		AIProperties properties = mock(AIProperties.class);
		AIProperties.ProviderSettings provider = mock(AIProperties.ProviderSettings.class);
		when(provider.enabled()).thenReturn(providerEnabled);
		when(provider.embeddingModel()).thenReturn(embeddingModel);
		when(properties.enabled()).thenReturn(enabled);
		when(properties.embedding()).thenReturn(
				new AIProperties.Embedding("gemini", batchSize, 6000, 250, interval, 3, Duration.ofSeconds(65)));
		when(properties.provider("gemini")).thenReturn(provider);
		return properties;
	}

	@Test
	void isBatchesTimesPauseAndAllowance() {
		// 382 chunks in batches of 16 is 24 requests; 24 x (12 s pause + 2 s request) = 336 s
		AIProperties properties = properties(true, true, "gemini-embedding-001", Duration.ofSeconds(12), 16);

		assertThat(IndexTimeEstimate.embeddingSeconds(properties, 382, 0)).isEqualTo(336);
	}

	@Test
	void roundsPartialBatchesUp() {
		AIProperties properties = properties(true, true, "m", Duration.ofSeconds(12), 16);

		assertThat(IndexTimeEstimate.embeddingSeconds(properties, 16, 0)).isEqualTo(14);
		assertThat(IndexTimeEstimate.embeddingSeconds(properties, 17, 0)).isEqualTo(28);
	}

	@Test
	void countsOnlyTheChunksThatHaveNoEmbeddingYet() {
		AIProperties properties = properties(true, true, "m", Duration.ofSeconds(12), 16);

		// 809 chunks of which 176 are embedded: 633 missing is 40 requests of 14 s
		assertThat(IndexTimeEstimate.embeddingSeconds(properties, 809, 176)).isEqualTo(40 * 14);
		// the count shrinks while the job runs
		assertThat(IndexTimeEstimate.embeddingSeconds(properties, 809, 800)).isEqualTo(14);
	}

	@Test
	void isZeroWhenEveryEmbeddingIsAlreadyStoredSoAReindexIsNotShownAsAWait() {
		AIProperties properties = properties(true, true, "m", Duration.ofSeconds(12), 16);

		assertThat(IndexTimeEstimate.embeddingSeconds(properties, 809, 809)).isZero();
		assertThat(IndexTimeEstimate.embeddingSeconds(properties, 809, 900)).isZero();
	}

	@Test
	void isUnknownWithoutAPauseBecauseTheTimeThenDependsOnTheProvider() {
		assertThat(IndexTimeEstimate.embeddingSeconds(properties(true, true, "m", Duration.ZERO, 16), 382, 0)).isNull();
	}

	@Test
	void isUnknownWhenEmbeddingsCannotBeMade() {
		Duration pause = Duration.ofSeconds(12);
		assertThat(IndexTimeEstimate.embeddingSeconds(properties(false, true, "m", pause, 16), 382, 0)).isNull();
		assertThat(IndexTimeEstimate.embeddingSeconds(properties(true, false, "m", pause, 16), 382, 0)).isNull();
		assertThat(IndexTimeEstimate.embeddingSeconds(properties(true, true, null, pause, 16), 382, 0)).isNull();
	}

	@Test
	void isUnknownUntilTheChunkCountIsKnown() {
		AIProperties properties = properties(true, true, "m", Duration.ofSeconds(12), 16);

		assertThat(IndexTimeEstimate.embeddingSeconds(properties, null, 0)).isNull();
		assertThat(IndexTimeEstimate.embeddingSeconds(properties, 0, 0)).isNull();
	}

	@Test
	void theConfiguredModelIsNullWhenEmbeddingsCannotBeMade() {
		Duration pause = Duration.ofSeconds(12);
		assertThat(IndexTimeEstimate.configuredModel(properties(true, true, "gemini-embedding-001", pause, 16)))
			.isEqualTo("gemini-embedding-001");
		assertThat(IndexTimeEstimate.configuredModel(properties(false, true, "m", pause, 16))).isNull();
		assertThat(IndexTimeEstimate.configuredModel(properties(true, false, "m", pause, 16))).isNull();
	}

}
