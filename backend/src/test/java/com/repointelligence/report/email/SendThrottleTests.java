package com.repointelligence.report.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.repointelligence.common.exception.SubmissionRateLimitException;
import com.repointelligence.support.MutableClock;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class SendThrottleTests {

	@Test
	void allowsTheLimitThenRefusesWithRetryAfterAndRecoversWhenTheHourPasses() {
		MutableClock clock = new MutableClock(java.time.Instant.parse("2026-01-01T00:00:00Z"));
		SendThrottle throttle = new SendThrottle(2, clock);
		throttle.acquire();
		clock.advance(Duration.ofMinutes(10));
		throttle.acquire();

		assertThatThrownBy(throttle::acquire).isInstanceOf(EmailRateLimitException.class)
			.isInstanceOf(SubmissionRateLimitException.class)
			.satisfies(ex -> assertThat(((SubmissionRateLimitException) ex).getRetryAfterSeconds()).isEqualTo(50 * 60));

		clock.advance(Duration.ofMinutes(51));
		throttle.acquire(); // the first send has left the window
		assertThatThrownBy(throttle::acquire).isInstanceOf(EmailRateLimitException.class);
	}

}
