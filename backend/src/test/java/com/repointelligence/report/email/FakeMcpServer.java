package com.repointelligence.report.email;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A stand-in for the Railway MCP server's SSE transport: GET /sse opens the event stream and announces the message
 * endpoint, POST /messages receives JSON-RPC and answers on the stream. Enough protocol for initialize,
 * tools/list and tools/call, with the x-api-key check the real server has.
 */
final class FakeMcpServer implements AutoCloseable {

	static final String API_KEY = "test-key";

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final HttpServer server;

	private volatile OutputStream stream;

	/** Whether tools/list advertises the attachments argument. */
	volatile boolean supportsAttachments = true;

	/** What tools/call answers: the text, and whether it is flagged as an error. */
	volatile String callText = "{\"success\":true,\"operation\":\"gmail_send_email\",\"messageId\":\"msg-1\"}";

	volatile boolean callIsError = false;

	final List<JsonNode> calls = new CopyOnWriteArrayList<>();

	final List<String> methods = new CopyOnWriteArrayList<>();

	FakeMcpServer() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.setExecutor(Executors.newCachedThreadPool());
		server.createContext("/sse", this::sse);
		server.createContext("/messages", this::message);
		server.start();
	}

	String url() {
		return "http://127.0.0.1:" + server.getAddress().getPort() + "/sse";
	}

	private boolean authorised(HttpExchange exchange) throws IOException {
		if (API_KEY.equals(exchange.getRequestHeaders().getFirst("x-api-key"))) {
			return true;
		}
		byte[] body = "{\"error\":\"Unauthorized\"}".getBytes(StandardCharsets.UTF_8);
		exchange.sendResponseHeaders(401, body.length);
		exchange.getResponseBody().write(body);
		exchange.close();
		return false;
	}

	private void sse(HttpExchange exchange) throws IOException {
		if (!authorised(exchange)) {
			return;
		}
		exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
		exchange.sendResponseHeaders(200, 0);
		stream = exchange.getResponseBody();
		push("endpoint", "/messages?sessionId=s1");
	}

	private synchronized void push(String event, String data) throws IOException {
		stream.write(("event: " + event + "\ndata: " + data + "\n\n").getBytes(StandardCharsets.UTF_8));
		stream.flush();
	}

	private void message(HttpExchange exchange) throws IOException {
		if (!authorised(exchange)) {
			return;
		}
		JsonNode request = JSON.readTree(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
		exchange.sendResponseHeaders(202, -1);
		exchange.close();
		String method = request.path("method").asString();
		methods.add(method);
		if (!request.has("id")) {
			return; // a notification
		}
		Map<String, Object> result = switch (method) {
			case "initialize" -> Map.of("protocolVersion", request.path("params").path("protocolVersion").asString(),
					"capabilities", Map.of("tools", Map.of()), "serverInfo", Map.of("name", "fake", "version", "1"));
			case "tools/list" -> Map.of("tools", List.of(tool()));
			case "tools/call" -> {
				calls.add(request.path("params"));
				Map<String, Object> call = new LinkedHashMap<>();
				call.put("content", List.of(Map.of("type", "text", "text", callText)));
				call.put("isError", callIsError);
				yield call;
			}
			default -> Map.of();
		};
		Map<String, Object> response = new LinkedHashMap<>();
		response.put("jsonrpc", "2.0");
		response.put("id", request.get("id"));
		response.put("result", result);
		push("message", JSON.writeValueAsString(response));
	}

	private Map<String, Object> tool() {
		Map<String, Object> properties = new LinkedHashMap<>();
		for (String name : new ArrayList<>(List.of("to", "subject", "body", "cc", "bcc", "isHtml"))) {
			properties.put(name, Map.of("type", "string"));
		}
		if (supportsAttachments) {
			properties.put("attachments", Map.of("type", "array"));
		}
		return Map.of("name", "gmail_send_email", "description", "send", "inputSchema",
				Map.of("type", "object", "properties", properties, "required", List.of("to", "subject", "body")));
	}

	@Override
	public void close() {
		server.stop(0);
	}

}
