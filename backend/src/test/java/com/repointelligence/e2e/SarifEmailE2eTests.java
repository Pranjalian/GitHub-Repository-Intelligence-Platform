package com.repointelligence.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.repointelligence.report.email.MailDeliveryException;
import com.repointelligence.report.email.MailSender;
import com.repointelligence.support.E2eTestBase;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

/** Emailing the SARIF export: the file that is attached is the one that is downloaded, and only approved people get it. */
@TestPropertySource(properties = { "sarif-email.enabled=true", "sarif-email.mcp-url=https://mcp.test/sse",
		"sarif-email.api-key=secret-key", "sarif-email.allowed-addresses=ops@corp.example", "sarif-email.max-sends-per-hour=100" })
class SarifEmailE2eTests extends E2eTestBase {

	static final String SHA = "a1".repeat(20);

	/** Records what would have been mailed; can be told to fail. */
	static class RecordingMailSender implements MailSender {

		final List<Message> sent = new CopyOnWriteArrayList<>();

		volatile boolean fail;

		@Override
		public Receipt send(Message message) {
			if (fail) {
				throw new MailDeliveryException("boom: the MCP server is down");
			}
			sent.add(message);
			return new Receipt("gmail-id-1");
		}

	}

	@TestConfiguration
	static class Config {

		@Bean
		@Primary
		RecordingMailSender recordingMailSender() {
			return new RecordingMailSender();
		}

	}

	@Autowired
	RecordingMailSender mail;

	@BeforeEach
	void reset() {
		mail.sent.clear();
		mail.fail = false;
	}

	private String url(Analysis a, String query) {
		return "/api/v1/repositories/" + a.repositoryId() + "/snapshots/" + a.snapshotId() + "/findings/export/email" + query;
	}

	private static String body(String... to) {
		return "{\"to\":[" + String.join(",", java.util.Arrays.stream(to).map(t -> "\"" + t + "\"").toList())
				+ "],\"note\":\"Please look at the secrets.\"}";
	}

	@Test
	void theAttachedFileIsTheSarifDownloadForTheSameFiltersAndTheNoteIsInTheBody() throws Exception {
		Analysis a = analyze("acme", "shop", SHA, RagIndexE2eTests.shop().build());
		String download = mockMvc.perform(get("/api/v1/repositories/" + a.repositoryId() + "/snapshots/" + a.snapshotId()
				+ "/findings/export?owasp=A07")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

		String response = mockMvc.perform(post(url(a, "?owasp=A07")).contentType(MediaType.APPLICATION_JSON)
			.content(body("Brahma.Dev@gmail.com", "ops@corp.example")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.recipients[0]").value("brahma.dev@gmail.com"))
			.andExpect(jsonPath("$.messageId").value("gmail-id-1"))
			.andExpect(jsonPath("$.fileName").value("acme-shop-a1a1a1a.sarif"))
			.andReturn()
			.getResponse()
			.getContentAsString();

		assertThat(mail.sent).hasSize(1);
		MailSender.Message sent = mail.sent.get(0);
		assertThat(sent.to()).containsExactly("brahma.dev@gmail.com", "ops@corp.example");
		assertThat(sent.attachmentName()).isEqualTo("acme-shop-a1a1a1a.sarif");
		assertThat(sent.attachmentMimeType()).isEqualTo("application/sarif+json");
		List<String> mailed = JsonPath.read(new String(sent.attachment(), StandardCharsets.UTF_8), "$.runs[0].results[*].ruleId");
		List<String> downloaded = JsonPath.read(download, "$.runs[0].results[*].ruleId");
		assertThat(mailed).isNotEmpty().containsExactlyElementsOf(downloaded);
		assertThat((Integer) JsonPath.read(response, "$.findingCount")).isEqualTo(mailed.size());
		assertThat(sent.subject()).startsWith("SARIF report: acme-shop-a1a1a1a (").contains("finding");
		assertThat(sent.body()).contains("Please look at the secrets.", "a1a1a1a1a1", "only those matching the filters");
		// no raw secret value reaches the mail, exactly as in the download
		assertThat(new String(sent.attachment(), StandardCharsets.UTF_8)).doesNotContain(RagIndexE2eTests.AWS_KEY);
		assertThat(sent.body()).doesNotContain(RagIndexE2eTests.AWS_KEY);
	}

	@Test
	void anUnapprovedOrMalformedRecipientIsRefusedAndNothingIsSent() throws Exception {
		Analysis a = analyze("acme", "shop", SHA, RagIndexE2eTests.shop().build());

		mockMvc.perform(post(url(a, "")).contentType(MediaType.APPLICATION_JSON).content(body("brahma@gmail.com", "stranger@gmail.com")))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("stranger@gmail.com")));
		mockMvc.perform(post(url(a, "")).contentType(MediaType.APPLICATION_JSON).content(body("brahma@gmail.com\\r\\nBcc: x@y.com")))
			.andExpect(status().isBadRequest());
		mockMvc.perform(post(url(a, "")).contentType(MediaType.APPLICATION_JSON).content("{\"to\":[]}"))
			.andExpect(status().isBadRequest());
		mockMvc.perform(post(url(a, "")).contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isBadRequest());

		assertThat(mail.sent).isEmpty();
	}

	@Test
	void aMailServerFailureIsA502WithAGenericMessage() throws Exception {
		Analysis a = analyze("acme", "shop", SHA, RagIndexE2eTests.shop().build());
		mail.fail = true;

		mockMvc.perform(post(url(a, "")).contentType(MediaType.APPLICATION_JSON).content(body("saksham@gmail.com")))
			.andExpect(status().isBadGateway())
			.andExpect(jsonPath("$.detail").value("The report could not be emailed. Try again, or download it instead."));
	}

	@Test
	void aSnapshotThatDoesNotBelongToTheRepositoryIsNotFoundAndNothingIsSent() throws Exception {
		Analysis a = analyze("acme", "shop", SHA, RagIndexE2eTests.shop().build());
		String other = "/api/v1/repositories/" + java.util.UUID.randomUUID() + "/snapshots/" + a.snapshotId()
				+ "/findings/export/email";

		mockMvc.perform(post(other).contentType(MediaType.APPLICATION_JSON).content(body("akansha@gmail.com")))
			.andExpect(status().isNotFound());
		assertThat(mail.sent).isEmpty();
	}

	@Test
	void theFeaturesEndpointTellsTheUiThatEmailingIsOn() throws Exception {
		mockMvc.perform(get("/api/v1/features"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.sarifEmail.enabled").value(true))
			.andExpect(jsonPath("$.sarifEmail.maxRecipients").value(3));
	}

}
