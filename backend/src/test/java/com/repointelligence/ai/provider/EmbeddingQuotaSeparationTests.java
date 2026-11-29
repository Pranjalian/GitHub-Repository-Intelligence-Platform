package com.repointelligence.ai.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

/** An embedding 429 and a chat 429 are different quotas: neither may pause the other. */
class EmbeddingQuotaSeparationTests {

	private final Clock clock = Clock.fixed(Instant.parse("2026-11-29T10:00:00Z"), ZoneOffset.UTC);

	private final ProviderAvailability availability = new ProviderAvailability(clock, Duration.ofSeconds(30),
			Duration.ofMinutes(5));

	private EmbeddingRouter router() {
		AIProperties properties = mock(AIProperties.class);
		when(properties.healthCacheTtl()).thenReturn(Duration.ofSeconds(30));
		return new EmbeddingRouter(properties, List.of(), availability, clock);
	}

	@Test
	void anEmbeddingRateLimitDoesNotPauseTheChatProvider() {
		Instant until = clock.instant().plusSeconds(60);

		router().report("gemini", EmbeddingResponse.rateLimited("m", "429", until));

		assertThat(availability.rateLimitedUntil("gemini#embedding")).isEqualTo(until);
		assertThat(availability.rateLimitedUntil("gemini")).isNull();
	}

	@Test
	void aChatRateLimitDoesNotPauseEmbeddings() {
		availability.markRateLimited("gemini", clock.instant().plusSeconds(60));

		EmbeddingModelService service = mock(EmbeddingModelService.class);
		when(service.getProviderId()).thenReturn("gemini");
		when(service.embeddingModel()).thenReturn("embed-model");
		when(service.embeddingHealth())
			.thenReturn(new EmbeddingHealth(ProviderHealth.up("ok", clock.instant()), "embed-model", "v1"));

		EmbeddingHealth health = router().health(service);

		assertThat(health.health().status()).isNotEqualTo(ProviderHealth.Status.RATE_LIMITED);
	}

}
