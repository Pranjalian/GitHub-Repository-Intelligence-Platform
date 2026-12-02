package com.repointelligence.report.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** The real MCP client against a fake SSE server: header auth, the attachment payload, and the failure paths. */
class McpSseMailSenderTests {

	private FakeMcpServer server;

	@BeforeEach
	void start() throws Exception {
		server = new FakeMcpServer();
	}

	@AfterEach
	void stop() {
		server.close();
	}

	private McpSseMailSender sender(String url, String key, boolean requireHttps) {
		return new McpSseMailSender(new SarifEmailProperties(true, url, key, List.of("brahma"), List.of(), 3, 8_388_608,
				Duration.ofSeconds(10), 20, requireHttps));
	}

	private static MailSender.Message message() {
		return new MailSender.Message(List.of("brahma@x.com"), "SARIF report: acme-shop-a1a1a1a (2 findings)", "Hello",
				"acme-shop-a1a1a1a.sarif", "application/sarif+json", "{\"version\":\"2.1.0\"}".getBytes(StandardCharsets.UTF_8));
	}

	@Test
	void sendsTheEmailWithTheFileAttachedAndReturnsTheMessageId() {
		MailSender.Receipt receipt = sender(server.url(), FakeMcpServer.API_KEY, false).send(message());

		assertThat(receipt.messageId()).isEqualTo("msg-1");
		assertThat(server.methods).containsSubsequence("initialize", "notifications/initialized", "tools/list", "tools/call");
		assertThat(server.calls).hasSize(1);
		JsonNode call = server.calls.get(0);
		assertThat(call.path("name").asString()).isEqualTo("gmail_send_email");
		JsonNode args = call.path("arguments");
		assertThat(args.path("to").get(0).asString()).isEqualTo("brahma@x.com");
		assertThat(args.path("subject").asString()).startsWith("SARIF report");
		assertThat(args.path("isHtml").asBoolean(true)).isFalse();
		JsonNode attachment = args.path("attachments").get(0);
		assertThat(attachment.path("filename").asString()).isEqualTo("acme-shop-a1a1a1a.sarif");
		assertThat(attachment.path("mimeType").asString()).isEqualTo("application/sarif+json");
		assertThat(new String(Base64.getDecoder().decode(attachment.path("contentBase64").asString()), StandardCharsets.UTF_8))
			.isEqualTo("{\"version\":\"2.1.0\"}");
	}

	@Test
	void refusesToSendWhenTheServerToolDoesNotTakeAttachmentsYet() {
		server.supportsAttachments = false;

		assertThatThrownBy(() -> sender(server.url(), FakeMcpServer.API_KEY, false).send(message()))
			.isInstanceOf(MailDeliveryException.class)
			.hasMessageContaining("does not accept attachments");
		assertThat(server.calls).as("nothing was sent").isEmpty();
	}

	@Test
	void aToolErrorBecomesADeliveryFailure() {
		server.callIsError = true;
		server.callText = "{\"error\":{\"code\":\"GMAIL_API_ERROR\"}}";

		assertThatThrownBy(() -> sender(server.url(), FakeMcpServer.API_KEY, false).send(message()))
			.isInstanceOf(MailDeliveryException.class)
			.hasMessageContaining("reported an error");
	}

	@Test
	void aWrongApiKeyIsADeliveryFailure() {
		assertThatThrownBy(() -> sender(server.url(), "wrong", false).send(message()))
			.isInstanceOf(MailDeliveryException.class);
		assertThat(server.calls).isEmpty();
	}

	@Test
	void anUnreachableServerIsADeliveryFailure() {
		String dead = server.url();
		server.close();
		assertThatThrownBy(() -> sender(dead, FakeMcpServer.API_KEY, false).send(message()))
			.isInstanceOf(MailDeliveryException.class);
	}

	@Test
	void plainHttpIsRefusedUnlessTheSettingAllowsIt() {
		assertThatThrownBy(() -> sender(server.url(), FakeMcpServer.API_KEY, true).send(message()))
			.isInstanceOf(MailDeliveryException.class)
			.hasMessageContaining("https");
		assertThat(server.methods).isEmpty();
	}

}
