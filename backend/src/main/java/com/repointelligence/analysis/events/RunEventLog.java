package com.repointelligence.analysis.events;

import com.repointelligence.common.security.SecretRedactor;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.springframework.stereotype.Service;

/**
 * A bounded, in-memory, per-run event log that the live-log stream (SSE) reads. It is deliberately not stored in
 * the database: it is a view of what is happening now, the durable facts stay in the run and its executions. Bounds:
 * at most {@value #MAX_EVENTS_PER_RUN} events per run (the oldest are dropped, with the sequence numbers staying
 * monotonic), at most {@value #MAX_RUNS} runs (the least recently used run is dropped), and messages are secret
 * scrubbed and cut to {@value #MAX_MESSAGE} characters. After a restart the log of an earlier run is empty.
 */
@Service
public class RunEventLog {

	public static final int MAX_EVENTS_PER_RUN = 300;

	public static final int MAX_RUNS = 100;

	public static final int MAX_MESSAGE = 300;

	/** Cancels a subscription. */
	public interface Subscription extends AutoCloseable {

		@Override
		void close();

	}

	private static final class RunLog {

		final Deque<RunEvent> events = new ArrayDeque<>();

		final List<Consumer<RunEvent>> subscribers = new CopyOnWriteArrayList<>();

		long nextSeq = 1;

		boolean finished;

	}

	private final Clock clock;

	private final Map<UUID, RunLog> logs = new LinkedHashMap<>(16, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<UUID, RunLog> eldest) {
			return size() > MAX_RUNS;
		}
	};

	public RunEventLog() {
		this(Clock.systemUTC());
	}

	public RunEventLog(Clock clock) {
		this.clock = clock;
	}

	public RunEvent publish(UUID runId, RunEvent.Kind kind, RunEvent.Level level, String message, String analyzerId,
			String status, Long durationMs, Map<String, Integer> counts) {
		RunEvent event;
		List<Consumer<RunEvent>> listeners;
		synchronized (this) {
			RunLog log = logs.computeIfAbsent(runId, id -> new RunLog());
			event = new RunEvent(log.nextSeq++, clock.instant(), kind, level, clean(message), analyzerId, status,
					durationMs, counts == null ? Map.of() : Map.copyOf(counts));
			log.events.addLast(event);
			while (log.events.size() > MAX_EVENTS_PER_RUN) {
				log.events.removeFirst();
			}
			log.finished |= event.terminal();
			listeners = log.subscribers;
			// notified inside the lock, so a subscriber that replays and then registers can never miss an event
			for (Consumer<RunEvent> listener : listeners) {
				try {
					listener.accept(event);
				}
				catch (RuntimeException ignored) {
					// one broken subscriber must never affect the analysis
				}
			}
		}
		return event;
	}

	/** Events after {@code afterSeq} (0 for all), oldest first. */
	public synchronized List<RunEvent> after(UUID runId, long afterSeq) {
		RunLog log = logs.get(runId);
		if (log == null) {
			return List.of();
		}
		List<RunEvent> out = new ArrayList<>();
		for (RunEvent event : log.events) {
			if (event.seq() > afterSeq) {
				out.add(event);
			}
		}
		return out;
	}

	/** Whether the run's last event (the finished marker) was published. */
	public synchronized boolean finished(UUID runId) {
		RunLog log = logs.get(runId);
		return log != null && log.finished;
	}

	/**
	 * Replays what was missed after {@code afterSeq}, then delivers new events to {@code listener}. The listener must
	 * return quickly (it runs on the analysis thread); the stream endpoint only queues the event.
	 */
	public synchronized Subscription subscribe(UUID runId, long afterSeq, Consumer<RunEvent> listener) {
		RunLog log = logs.computeIfAbsent(runId, id -> new RunLog());
		for (RunEvent event : log.events) {
			if (event.seq() > afterSeq) {
				listener.accept(event);
			}
		}
		log.subscribers.add(listener);
		return () -> log.subscribers.remove(listener);
	}

	private static String clean(String message) {
		String redacted = SecretRedactor.redact(message == null ? "" : message.replaceAll("[\\r\\n\\t]+", " "));
		return redacted.length() <= MAX_MESSAGE ? redacted : redacted.substring(0, MAX_MESSAGE - 1) + "…";
	}

}
