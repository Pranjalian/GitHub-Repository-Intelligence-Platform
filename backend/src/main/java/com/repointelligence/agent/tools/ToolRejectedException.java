package com.repointelligence.agent.tools;

/** A call that the registry refused (unknown tool, tool not allowed for the role, or a bad argument). */
public class ToolRejectedException extends RuntimeException {

	public ToolRejectedException(String message) {
		super(message);
	}

}
