package com.repointelligence.report.email;

import com.repointelligence.common.exception.SubmissionRateLimitException;

/** Too many report emails in the last hour: 429 with Retry-After (handled like the submission limit). */
public class EmailRateLimitException extends SubmissionRateLimitException {

	public EmailRateLimitException(long retryAfterSeconds) {
		super("Too many report emails. Try again in " + retryAfterSeconds + " seconds.", retryAfterSeconds);
	}

}
