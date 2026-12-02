package com.repointelligence.report.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.repointelligence.common.exception.ApiException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class SarifEmailServiceTests {

	@Test
	void whenSwitchedOffOrNotConfiguredNothingIsSentAndTheAnswerIs503() {
		for (SarifEmailProperties props : List.of(
				new SarifEmailProperties(false, "https://m/sse", "k", List.of("brahma"), List.of(), 3, 1024, Duration.ofSeconds(5), 20, true),
				new SarifEmailProperties(true, "", "k", List.of("brahma"), List.of(), 3, 1024, Duration.ofSeconds(5), 20, true),
				new SarifEmailProperties(true, "https://m/sse", " ", List.of("brahma"), List.of(), 3, 1024, Duration.ofSeconds(5), 20, true))) {
			SarifEmailService service = new SarifEmailService(null, message -> {
				throw new AssertionError("must not send");
			}, new RecipientPolicy(props), new SendThrottle(5, java.time.Clock.systemUTC()), props);

			assertThat(service.available()).isFalse();
			assertThatThrownBy(() -> service.send(UUID.randomUUID(), UUID.randomUUID(), List.of("brahma@x.com"), null, null,
					null, null, null, null, null, null, null)).isInstanceOf(ApiException.class)
				.satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
		}
	}

	@Test
	void theApiKeyNeverAppearsInTheTextFormOfTheSettings() {
		SarifEmailProperties props = new SarifEmailProperties(true, "https://m/sse", "super-secret", List.of(), List.of(), 3,
				1024, Duration.ofSeconds(5), 20, true);
		assertThat(props.toString()).doesNotContain("super-secret").contains("***");
	}

}
