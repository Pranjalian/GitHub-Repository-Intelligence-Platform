package com.repointelligence.report.email;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;

/** At most {@code limit} sends per rolling hour for the whole instance (in memory, one replica). */
public class SendThrottle {

	private static final Duration WINDOW = Duration.ofHours(1);

	private final Clock clock;

	private final int limit;

	private final Deque<Instant> sends = new ArrayDeque<>();

	public SendThrottle(int limit, Clock clock) {
		this.limit = limit;
		this.clock = clock;
	}

	/** Records a send, or throws a 429 saying when the next one is allowed. Refused attempts are not counted. */
	public synchronized void acquire() {
		Instant now = clock.instant();
		while (!sends.isEmpty() && !sends.peekFirst().plus(WINDOW).isAfter(now)) {
			sends.pollFirst();
		}
		if (sends.size() >= limit) {
			long wait = Math.max(1, Duration.between(now, sends.peekFirst().plus(WINDOW)).toSeconds());
			throw new EmailRateLimitException(wait);
		}
		sends.addLast(now);
	}

}
