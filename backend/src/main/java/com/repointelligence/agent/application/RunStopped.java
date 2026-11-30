package com.repointelligence.agent.application;

import com.repointelligence.agent.domain.AgentRunStatus;

/** Unwinds the workflow when a budget is used up or the user cancelled; the run still ends with a (partial) report. */
class RunStopped extends RuntimeException {

	private final AgentRunStatus status;

	RunStopped(AgentRunStatus status, String reason) {
		super(reason, null, false, false);
		this.status = status;
	}

	AgentRunStatus status() {
		return status;
	}

}
