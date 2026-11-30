package com.repointelligence.analysis.events;

import java.time.Instant;
import java.util.Map;

/**
 * One line of a run's live log. Built only from structured facts the platform itself knows (a phase, an analyzer id
 * and its status, counts); raw output of a scanner or process is never copied in, and {@code message} is secret
 * scrubbed and length-capped before it is stored. {@code seq} increases by one per run and is the SSE event id.
 */
public record RunEvent(long seq, Instant at, Kind kind, Level level, String message, String analyzerId, String status,
		Long durationMs, Map<String, Integer> counts) {

	public enum Kind {
		/** Run state changes: started, ingested, detection, plan, finished. */
		RUN,
		/** One analyzer reached a result. */
		ANALYZER
	}

	public enum Level {
		INFO, WARN, ERROR
	}

	/** The last event of a run's log; a stream ends after it. */
	public boolean terminal() {
		return kind == Kind.RUN && "FINISHED".equals(status);
	}

}
