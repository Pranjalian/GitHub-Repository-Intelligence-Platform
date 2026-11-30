package com.repointelligence.agent.domain;

/** SUCCESS; WARN (finished but with a limitation); FAILED; SKIPPED (not run, with a reason); REJECTED (a proposed call the backend refused). */
public enum AgentStepStatus {

	SUCCESS, WARN, FAILED, SKIPPED, REJECTED

}
