package com.repointelligence.report.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.repointelligence.common.exception.BadRequestException;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class RecipientPolicyTests {

	static SarifEmailProperties props(List<String> words, List<String> exact, int max) {
		return new SarifEmailProperties(true, "https://mcp.example/sse", "key", words, exact, max, 8_388_608,
				Duration.ofSeconds(5), 20, true);
	}

	private final RecipientPolicy policy = new RecipientPolicy(
			props(List.of("brahma", "saksham", "akansha"), List.of("ops@corp.example"), 3));

	@Test
	void anAddressWhoseNamePartContainsAnApprovedWordIsAccepted() {
		assertThat(policy.check(List.of("cctobrahma@gmail.com", "Saksham.K@Outlook.com", " akansha99@x.io ")))
			.containsExactly("cctobrahma@gmail.com", "saksham.k@outlook.com", "akansha99@x.io");
	}

	@Test
	void anExactlyListedAddressIsAcceptedEvenWithoutAnApprovedWord() {
		assertThat(policy.check(List.of("OPS@corp.example"))).containsExactly("ops@corp.example");
	}

	@Test
	void theDomainNeverGrantsAccess() {
		assertThatThrownBy(() -> policy.check(List.of("stranger@brahma.com")))
			.isInstanceOf(BadRequestException.class)
			.hasMessageContaining("stranger@brahma.com");
		assertThatThrownBy(() -> policy.check(List.of("other@corp.example"))).isInstanceOf(BadRequestException.class);
	}

	@Test
	void oneRefusedAddressRefusesTheWholeSend() {
		assertThatThrownBy(() -> policy.check(List.of("brahma@gmail.com", "nobody@gmail.com")))
			.isInstanceOf(BadRequestException.class)
			.hasMessageContaining("nobody@gmail.com")
			.hasMessageNotContaining("Not approved: brahma");
	}

	@Test
	void anythingThatCouldAddAHeaderOrAnotherRecipientIsInvalid() {
		for (String bad : List.of("brahma@gmail.com\r\nBcc: x@y.com", "brahma@gmail.com, evil@x.com", "Brahma <b@x.com>",
				"\"brahma\"@x.com", "brahma@", "brahma", "brahma@@x.com", "brahma@x", "", "  ", "brahma@x.com;y@z.com")) {
			assertThatThrownBy(() -> policy.check(List.of(bad))).as(bad).isInstanceOf(BadRequestException.class);
		}
	}

	@Test
	void duplicatesAreMergedAndTheCountIsCapped() {
		assertThat(policy.check(List.of("brahma@x.com", "BRAHMA@x.com"))).containsExactly("brahma@x.com");
		assertThatThrownBy(() -> policy.check(List.of("brahma1@x.com", "brahma2@x.com", "brahma3@x.com", "brahma4@x.com")))
			.hasMessageContaining("At most 3");
		assertThatThrownBy(() -> policy.check(List.of())).isInstanceOf(BadRequestException.class);
		assertThatThrownBy(() -> policy.check(null)).isInstanceOf(BadRequestException.class);
	}

	@Test
	void anEmptyWordListAndEmptyAddressListApprovesNobody() {
		RecipientPolicy none = new RecipientPolicy(props(List.of(), List.of(), 3));
		assertThatThrownBy(() -> none.check(List.of("brahma@x.com"))).isInstanceOf(BadRequestException.class);
		RecipientPolicy blankWord = new RecipientPolicy(props(List.of(" "), List.of(), 3));
		assertThatThrownBy(() -> blankWord.check(List.of("anyone@x.com"))).isInstanceOf(BadRequestException.class);
	}

}
