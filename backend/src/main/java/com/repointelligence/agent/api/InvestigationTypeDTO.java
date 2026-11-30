package com.repointelligence.agent.api;

import java.util.List;

/** One kind of investigation with the budgets that are actually configured (not estimates). */
public record InvestigationTypeDTO(String id, String title, String tag, String description, boolean recommended,
		List<Role> specialists, Budget budget, List<String> scope) {

	public record Role(String id, int number, String title) {
	}

	public record Budget(int maxAiCalls, int maxTokens, int maxToolInvocations, long maxDurationSeconds) {
	}

}
