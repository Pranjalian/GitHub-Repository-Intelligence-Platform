package com.repointelligence.analysis.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RunEventLogTests {

	private final RunEventLog log = new RunEventLog();

	private RunEvent info(UUID run, String message) {
		return log.publish(run, RunEvent.Kind.RUN, RunEvent.Level.INFO, message, null, "STARTED", null, null);
	}

	@Test
	void sequenceNumbersCountUpPerRunAndReplayStartsAfterTheGivenOne() {
		UUID a = UUID.randomUUID();
		UUID b = UUID.randomUUID();
		info(a, "one");
		info(a, "two");
		info(b, "other run");
		info(a, "three");

		assertThat(log.after(a, 0)).extracting(RunEvent::seq).containsExactly(1L, 2L, 3L);
		assertThat(log.after(a, 2)).extracting(RunEvent::message).containsExactly("three");
		assertThat(log.after(b, 0)).extracting(RunEvent::seq).containsExactly(1L);
		assertThat(log.after(UUID.randomUUID(), 0)).isEmpty();
	}

	@Test
	void aSubscriberGetsWhatItMissedAndThenNewEventsWithNoGapAndNoDuplicate() {
		UUID run = UUID.randomUUID();
		info(run, "before 1");
		info(run, "before 2");
		List<Long> seen = new ArrayList<>();

		try (var subscription = log.subscribe(run, 1, event -> seen.add(event.seq()))) {
			info(run, "after");
			assertThat(seen).containsExactly(2L, 3L);
		}
		info(run, "after close");
		assertThat(seen).as("no events after the subscription was closed").containsExactly(2L, 3L);
	}

	@Test
	void aBrokenSubscriberNeverBreaksPublishing() {
		UUID run = UUID.randomUUID();
		log.subscribe(run, 0, event -> {
			throw new IllegalStateException("client gone");
		});
		assertThat(info(run, "still published").seq()).isEqualTo(1);
	}

	@Test
	void eachRunKeepsOnlyTheNewestEventsButSequenceNumbersStayMonotonic() {
		UUID run = UUID.randomUUID();
		for (int i = 1; i <= RunEventLog.MAX_EVENTS_PER_RUN + 50; i++) {
			info(run, "event " + i);
		}
		List<RunEvent> kept = log.after(run, 0);
		assertThat(kept).hasSize(RunEventLog.MAX_EVENTS_PER_RUN);
		assertThat(kept.get(0).seq()).isEqualTo(51L);
		assertThat(kept.get(kept.size() - 1).seq()).isEqualTo(RunEventLog.MAX_EVENTS_PER_RUN + 50L);
	}

	@Test
	void theLeastRecentlyUsedRunIsDroppedWhenTooManyRunsAreTracked() {
		UUID first = UUID.randomUUID();
		info(first, "oldest");
		for (int i = 0; i < RunEventLog.MAX_RUNS; i++) {
			info(UUID.randomUUID(), "newer");
		}
		assertThat(log.after(first, 0)).isEmpty();
	}

	@Test
	void messagesAreScrubbedOfSecretsFlattenedAndCapped() {
		UUID run = UUID.randomUUID();
		RunEvent secret = info(run, "found token AKIA4HVZ7QK2M9TXR3WB and password=Sup3rS3cretPassw0rd\nline two");
		assertThat(secret.message()).doesNotContain("AKIA4HVZ7QK2M9TXR3WB").doesNotContain("Sup3rS3cretPassw0rd")
			.doesNotContain("\n");
		assertThat(info(run, "x".repeat(5000)).message()).hasSize(RunEventLog.MAX_MESSAGE);
	}

	@Test
	void theFinishedMarkerIsRememberedAndEndsTheStream() {
		UUID run = UUID.randomUUID();
		assertThat(log.finished(run)).isFalse();
		RunEvent finished = log.publish(run, RunEvent.Kind.RUN, RunEvent.Level.INFO, "done", null, "FINISHED", null,
				Map.of());
		assertThat(finished.terminal()).isTrue();
		assertThat(log.finished(run)).isTrue();
		assertThat(info(UUID.randomUUID(), "other").terminal()).isFalse();
	}

}
