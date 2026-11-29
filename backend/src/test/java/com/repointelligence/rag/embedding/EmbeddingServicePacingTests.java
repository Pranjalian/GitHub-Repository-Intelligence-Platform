package com.repointelligence.rag.embedding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.repointelligence.ai.application.AIUsageService;
import com.repointelligence.ai.provider.AIProperties;
import com.repointelligence.ai.provider.AIStatus;
import com.repointelligence.ai.provider.EmbeddingModelService;
import com.repointelligence.ai.provider.EmbeddingPurpose;
import com.repointelligence.ai.provider.EmbeddingResponse;
import com.repointelligence.ai.provider.EmbeddingRouter;
import com.repointelligence.rag.chunking.ChunkType;
import com.repointelligence.rag.indexing.ChunkStore;
import com.repointelligence.rag.indexing.EmbeddingStatus;
import com.repointelligence.rag.indexing.StoredChunk;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;

/** Pacing between embedding requests and the retry after a rate-limit answer (HTTP 429). */
class EmbeddingServicePacingTests {

	private static final String MODEL = "embed-model";

	private static final String VERSION = "v1";

	private final UUID snapshotId = UUID.randomUUID();

	private final UUID repositoryId = UUID.randomUUID();

	private EmbeddingModelService provider;

	private EmbeddingRouter router;

	private ChunkStore chunks;

	private final List<Long> sleeps = new ArrayList<>();

	@BeforeEach
	void setUp() {
		provider = mock(EmbeddingModelService.class);
		router = mock(EmbeddingRouter.class);
		chunks = mock(ChunkStore.class);
		when(router.select(true))
			.thenReturn(new EmbeddingRouter.Selection(provider, "gemini", MODEL, VERSION, null, false));
	}

	private EmbeddingService service(Duration interval, int retries, Duration wait) {
		AIProperties properties = mock(AIProperties.class);
		when(properties.embedding()).thenReturn(new AIProperties.Embedding("gemini", 2, 6000, 250, interval, retries, wait));
		EmbeddingStore store = mock(EmbeddingStore.class);
		// a model without vectors yet has no dimension (Mockito would answer 0 for an Integer)
		when(store.dimensions(any(), any())).thenReturn(null);
		return new EmbeddingService(router, chunks, store, mock(AIUsageService.class), properties) {
			@Override
			protected void sleep(long millis) {
				sleeps.add(millis);
			}
		};
	}

	private void chunkCount(int total, int embeddedAfter) {
		List<StoredChunk> missing = new ArrayList<>();
		for (int i = 0; i < total; i++) {
			missing.add(new StoredChunk(UUID.randomUUID(), "A.java", "Java", "source", null, null, null, ChunkType.CLASS,
					null, 1, 2, "content " + i, "hash" + i, false));
		}
		when(chunks.count(snapshotId, repositoryId)).thenReturn(total);
		when(chunks.missingEmbeddings(snapshotId, repositoryId, MODEL, VERSION)).thenReturn(missing);
		when(chunks.embeddedCount(snapshotId, repositoryId, MODEL, VERSION)).thenReturn(0, embeddedAfter);
	}

	private static EmbeddingResponse ok(int inputs) {
		List<float[]> vectors = new ArrayList<>();
		for (int i = 0; i < inputs; i++) {
			vectors.add(new float[] { 1f, 2f });
		}
		return EmbeddingResponse.ok(MODEL, vectors, 10);
	}

	private static EmbeddingResponse rateLimited(Instant retryAfter) {
		return EmbeddingResponse.rateLimited(MODEL, "Gemini quota or rate limit reached (HTTP 429).", retryAfter);
	}

	private EmbeddingService.Outcome run(EmbeddingService service) {
		return service.embedSnapshot(snapshotId, repositoryId, true, () -> false);
	}

	@Test
	void requestsAreSpacedByTheBatchInterval() {
		chunkCount(6, 6); // three batches of two
		when(provider.embed(ArgumentMatchers.<List<String>>any(), eq(EmbeddingPurpose.DOCUMENT))).thenReturn(ok(2));

		EmbeddingService.Outcome outcome = run(service(Duration.ofSeconds(12), 3, Duration.ofSeconds(65)));

		assertThat(outcome.status()).isEqualTo(EmbeddingStatus.COMPLETED);
		verify(provider, times(3)).embed(ArgumentMatchers.<List<String>>any(), any());
		// a pause between batches, not before the first: two pauses of 12 s, slept in slices of at most one second
		assertThat(sleeps.stream().mapToLong(Long::longValue).sum()).isEqualTo(24_000);
		assertThat(sleeps).allMatch(ms -> ms <= 1000);
	}

	@Test
	void noIntervalMeansNoPause() {
		chunkCount(4, 4);
		when(provider.embed(ArgumentMatchers.<List<String>>any(), any())).thenReturn(ok(2));

		run(service(Duration.ZERO, 3, Duration.ofSeconds(65)));

		assertThat(sleeps).isEmpty();
	}

	@Test
	void aRateLimitedBatchIsRetriedAfterTheWaitAndTheJobCompletes() {
		chunkCount(2, 2); // one batch
		when(provider.embed(ArgumentMatchers.<List<String>>any(), any())).thenReturn(rateLimited(null), ok(2));

		EmbeddingService.Outcome outcome = run(service(Duration.ZERO, 3, Duration.ofSeconds(65)));

		assertThat(outcome.status()).isEqualTo(EmbeddingStatus.COMPLETED);
		verify(provider, times(2)).embed(ArgumentMatchers.<List<String>>any(), any());
		assertThat(sleeps.stream().mapToLong(Long::longValue).sum()).isEqualTo(65_000);
		// the wait is not reported, so the provider is not marked unavailable while the job waits for its quota
		verify(router, never()).report(any(), ArgumentMatchers.argThat(r -> r.status() == AIStatus.RATE_LIMITED));
	}

	@Test
	void aProviderGivenWaitIsUsedWhenItIsShort() {
		chunkCount(2, 2);
		when(provider.embed(ArgumentMatchers.<List<String>>any(), any()))
			.thenReturn(rateLimited(Instant.now().plusSeconds(20)), ok(2));

		run(service(Duration.ZERO, 3, Duration.ofSeconds(65)));

		long slept = sleeps.stream().mapToLong(Long::longValue).sum();
		assertThat(slept).isBetween(18_000L, 22_000L); // about 20 s plus the one second margin
	}

	@Test
	void theJobStopsAsPartialAfterTheRetriesAreUsedUp() {
		chunkCount(4, 2); // the first batch is saved, the second never gets through
		when(provider.embed(ArgumentMatchers.<List<String>>any(), any()))
			.thenReturn(ok(2), rateLimited(null), rateLimited(null), rateLimited(null));

		EmbeddingService.Outcome outcome = run(service(Duration.ZERO, 2, Duration.ofSeconds(65)));

		assertThat(outcome.status()).isEqualTo(EmbeddingStatus.PARTIAL);
		assertThat(outcome.detail()).contains("429");
		// one good call, then the first attempt and two retries of the second batch
		verify(provider, times(4)).embed(ArgumentMatchers.<List<String>>any(), any());
		assertThat(sleeps.stream().mapToLong(Long::longValue).sum()).isEqualTo(130_000);
		// only the final answer is reported, once
		verify(router, times(1)).report(eq("gemini"), ArgumentMatchers.argThat(r -> r.status() == AIStatus.RATE_LIMITED));
	}

	@Test
	void aDailyQuotaWaitIsNotWaitedOut() {
		chunkCount(2, 0);
		when(provider.embed(ArgumentMatchers.<List<String>>any(), any()))
			.thenReturn(rateLimited(Instant.now().plus(Duration.ofHours(5))));

		EmbeddingService.Outcome outcome = run(service(Duration.ZERO, 3, Duration.ofSeconds(65)));

		assertThat(outcome.status()).isEqualTo(EmbeddingStatus.UNAVAILABLE);
		verify(provider, times(1)).embed(ArgumentMatchers.<List<String>>any(), any());
		assertThat(sleeps).isEmpty();
		verify(router, times(1)).report(eq("gemini"), ArgumentMatchers.argThat(r -> r.status() == AIStatus.RATE_LIMITED));
	}

	@Test
	void aStoppedJobDoesNotSleepOutAPause() {
		chunkCount(4, 2);
		when(provider.embed(ArgumentMatchers.<List<String>>any(), any())).thenReturn(ok(2));
		int[] checks = { 0 };

		// the job is stopped just before the second batch's pause
		EmbeddingService.Outcome outcome = service(Duration.ofSeconds(30), 3, Duration.ofSeconds(65))
			.embedSnapshot(snapshotId, repositoryId, true, () -> ++checks[0] > 1);

		assertThat(outcome.status()).isEqualTo(EmbeddingStatus.PARTIAL);
		assertThat(outcome.detail()).contains("stopped");
		assertThat(sleeps).isEmpty();
	}

}
