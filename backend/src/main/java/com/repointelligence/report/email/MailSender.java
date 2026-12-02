package com.repointelligence.report.email;

import java.util.List;

/** Sends one email with one attachment. The only implementation talks to the MCP server. */
public interface MailSender {

	/** A plain-text email with a single attached file. */
	record Message(List<String> to, String subject, String body, String attachmentName, String attachmentMimeType,
			byte[] attachment) {
	}

	/** What the mail server reported. {@code messageId} may be null when the server did not say. */
	record Receipt(String messageId) {
	}

	/** @throws MailDeliveryException when the mail could not be handed to the mail server */
	Receipt send(Message message);

}
