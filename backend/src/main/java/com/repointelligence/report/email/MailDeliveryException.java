package com.repointelligence.report.email;

/** The MCP server could not be reached, refused the call, or reported that Gmail failed. The reason is safe to log. */
public class MailDeliveryException extends RuntimeException {

	public MailDeliveryException(String message) {
		super(message);
	}

	public MailDeliveryException(String message, Throwable cause) {
		super(message, cause);
	}

}
