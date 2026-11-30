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

		assertThat(IndexTimeEstimate.embeddingSeconds(properties, 382)).isEqualTo(336);
	}

	@Test
	void roundsPartialBatchesUp() {
		AIProperties properties = properties(true, true, "m", Duration.ofSeconds(12), 16);

		assertThat(IndexTimeEstimate.embeddingSeconds(properties, 16)).isEqualTo(14);
		assertThat(IndexTimeEstimate.embeddingSeconds(properties, 17)).isEqualTo(28);
	}

	@Test
	void isUnknownWithoutAPauseBecauseTheTimeThenDependsOnTheProvider() {
		assertThat(IndexTimeEstimate.embeddingSeconds(properties(true, true, "m", Duration.ZERO, 16), 382)).isNull();
	}

	@Test
	void isUnknownWhenEmbeddingsCannotBeMade() {
		Duration pause = Duration.ofSeconds(12);
		assertThat(IndexTimeEstimate.embeddingSeconds(properties(false, true, "m", pause, 16), 382)).isNull();
		assertThat(IndexTimeEstimate.embeddingSeconds(properties(true, false, "m", pause, 16), 382)).isNull();
		assertThat(IndexTimeEstimate.embeddingSeconds(properties(true, true, null, pause, 16), 382)).isNull();
	}

	@Test
	void isUnknownUntilTheChunkCountIsKnown() {
		AIProperties properties = properties(true, true, "m", Duration.ofSeconds(12), 16);

		assertThat(IndexTimeEstimate.embeddingSeconds(properties, null)).isNull();
		assertThat(IndexTimeEstimate.embeddingSeconds(properties, 0)).isNull();
	}

}
