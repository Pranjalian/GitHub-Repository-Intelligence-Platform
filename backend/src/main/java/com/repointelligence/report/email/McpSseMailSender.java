package com.repointelligence.report.email;

import com.repointelligence.common.security.SecretRedactor;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientSseClientTransport;
import io.modelcontextprotocol.spec.McpSchema;
import java.net.URI;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sends mail by calling the {@code gmail_send_email} tool of the MCP server on Railway, over its SSE transport
 * (GET /sse, then POST /messages), authenticated with the {@code x-api-key} header. One short-lived connection
 * per email: connect, check the tool can take attachments, call it, close.
 *
 * <p>
 * The attachment check matters: a server that does not know the {@code attachments} argument would silently
 * drop it and still report success, so the sender refuses to send unless the tool advertises that argument.
 */
public class McpSseMailSender implements MailSender {

	static final String TOOL = "gmail_send_email";

	private static final Logger log = LoggerFactory.getLogger(McpSseMailSender.class);

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final SarifEmailProperties properties;

	public McpSseMailSender(SarifEmailProperties properties) {
		this.properties = properties;
	}

	@Override
	public Receipt send(Message message) {
		URI sse = endpoint();
		HttpClientSseClientTransport transport = HttpClientSseClientTransport
			.builder(sse.getScheme() + "://" + sse.getRawAuthority())
			.sseEndpoint(sse.getRawPath() + (sse.getRawQuery() == null ? "" : "?" + sse.getRawQuery()))
			.connectTimeout(properties.timeout())
			.httpRequestCustomizer((request, method, uri, body, context) -> request.header("x-api-key", properties.apiKey()))
			.build();
		try (McpSyncClient client = McpClient.sync(transport)
			.requestTimeout(properties.timeout())
			.initializationTimeout(properties.timeout())
			.clientInfo(new McpSchema.Implementation("repo-intelligence", "1.0"))
			.build()) {
			client.initialize();
			requireAttachmentSupport(client);
			McpSchema.CallToolResult result = client.callTool(new McpSchema.CallToolRequest(TOOL, arguments(message)));
			return receipt(result);
		}
		catch (MailDeliveryException ex) {
			throw ex;
		}
		catch (RuntimeException ex) {
			// The SDK's messages can echo the request; keep the cause for the log, redacted, and say little outside.
			throw new MailDeliveryException("MCP call failed: " + SecretRedactor.redact(String.valueOf(ex.getMessage())), ex);
		}
	}

	private URI endpoint() {
		URI uri;
		try {
			uri = URI.create(properties.mcpUrl().trim());
		}
		catch (IllegalArgumentException ex) {
			throw new MailDeliveryException("The MCP address is not a valid URL");
		}
		String scheme = uri.getScheme() == null ? "" : uri.getScheme();
		if (uri.getRawAuthority() == null || !(scheme.equals("https") || (scheme.equals("http") && !properties.requireHttps()))) {
			throw new MailDeliveryException("The MCP address must be an https URL");
		}
		if (uri.getRawPath() == null || uri.getRawPath().isEmpty()) {
			return URI.create(uri + "/sse");
		}
		return uri;
	}

	private static void requireAttachmentSupport(McpSyncClient client) {
		boolean supported = client.listTools()
			.tools()
			.stream()
			.filter(t -> TOOL.equals(t.name()))
			.anyMatch(t -> t.inputSchema() != null && t.inputSchema().get("properties") instanceof Map<?, ?> properties
					&& properties.containsKey("attachments"));
		if (!supported) {
			throw new MailDeliveryException(
					"The MCP server's " + TOOL + " tool does not accept attachments yet; deploy the attachment change first");
		}
	}

	static Map<String, Object> arguments(Message message) {
		Map<String, Object> attachment = Map.of("filename", message.attachmentName(), "mimeType",
				message.attachmentMimeType(), "contentBase64", Base64.getEncoder().encodeToString(message.attachment()));
		return Map.of("to", message.to(), "subject", message.subject(), "body", message.body(), "isHtml", false,
				"attachments", List.of(attachment));
	}

	private static Receipt receipt(McpSchema.CallToolResult result) {
		String text = result.content() == null ? "" : result.content()
			.stream()
			.filter(McpSchema.TextContent.class::isInstance)
			.map(c -> ((McpSchema.TextContent) c).text())
			.findFirst()
			.orElse("");
		if (Boolean.TRUE.equals(result.isError())) {
			log.warn("MCP {} reported an error: {}", TOOL, SecretRedactor.redact(text.length() > 300 ? text.substring(0, 300) : text));
			throw new MailDeliveryException("The MCP server reported an error sending the email");
		}
		try {
			JsonNode node = JSON.readTree(text);
			if (node.path("success").asBoolean(true) == false) {
				throw new MailDeliveryException("The MCP server did not confirm the send");
			}
			String id = node.path("messageId").asString("");
			return new Receipt(id.isBlank() ? null : id);
		}
		catch (MailDeliveryException ex) {
			throw ex;
		}
		catch (RuntimeException ex) {
			return new Receipt(null); // sent, but the confirmation was not JSON
		}
	}

}
