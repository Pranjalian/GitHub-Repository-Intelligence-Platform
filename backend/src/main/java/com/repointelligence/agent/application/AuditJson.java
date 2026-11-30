package com.repointelligence.agent.application;

import com.repointelligence.common.security.SecretRedactor;
import tools.jackson.databind.json.JsonMapper;

/** JSON texts for the audit trail: secret-redacted, always valid JSON, bounded. */
final class AuditJson {

	static final JsonMapper JSON = JsonMapper.builder().build();

	/** Larger payloads are replaced by a marker that says how large they were. */
	static final int MAX_CHARS = 60_000;

	private AuditJson() {
	}

	/** The consolidated report: secret-redacted like everything stored, but never replaced by a size marker. */
	static String report(Object value) {
		String redacted = SecretRedactor.redact(JSON.writeValueAsString(value));
		try {
			JSON.readTree(redacted);
			return redacted;
		}
		catch (RuntimeException ex) {
			throw new IllegalStateException("The redacted report is not valid JSON");
		}
	}

	static String of(Object value) {
		String json;
		try {
			json = JSON.writeValueAsString(value);
		}
		catch (RuntimeException ex) {
			return "{\"unserialisable\":true}";
		}
		String redacted = SecretRedactor.redact(json);
		if (redacted.length() > MAX_CHARS) {
			return "{\"truncated\":true,\"originalChars\":" + json.length() + "}";
		}
		try {
			JSON.readTree(redacted);
			return redacted;
		}
		catch (RuntimeException ex) {
			// redaction cut through a JSON token: keep the redacted text as a string instead
			return JSON.writeValueAsString(redacted);
		}
	}

	static String text(String value, int max) {
		if (value == null) {
			return null;
		}
		String redacted = SecretRedactor.redact(value);
		return redacted.length() > max ? redacted.substring(0, max) + "..." : redacted;
	}

}
