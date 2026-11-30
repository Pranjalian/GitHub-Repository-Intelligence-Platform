package com.repointelligence.agent.domain;

/** Life cycle of an investigation. {@link #BUDGET_REACHED} still has a (partial) report. */
public enum AgentRunStatus {

	QUEUED, RUNNING, COMPLETED, BUDGET_REACHED, FAILED, CANCELLED;

	public boolean terminal() {
		return this != QUEUED && this != RUNNING;
	}

	/** Terminal states that carry a report. */
	public boolean hasReport() {
		return this == COMPLETED || this == BUDGET_REACHED || this == CANCELLED;
	}

}
