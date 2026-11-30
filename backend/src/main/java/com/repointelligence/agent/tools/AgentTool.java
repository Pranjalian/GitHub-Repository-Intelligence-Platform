package com.repointelligence.agent.tools;

import java.util.Map;
import java.util.regex.Pattern;

/**
 * A read-only backend capability an investigation may use. A tool wraps an existing service (report,
 * findings, architecture, impact, search); it has no way to change files, git history, the database or the
 * environment, and it only ever sees the repository, snapshot and run of the investigation (taken from the
 * {@link ToolContext}, never from arguments). Which roles may call which tool is decided in
 * {@link AgentToolRegistry}, in code, not by anything a model says.
 */
public interface AgentTool {

	String id();

	String description();

	/** The accepted arguments: name to rule. Anything else is rejected before the tool runs. */
	Map<String, ArgumentRule> arguments();

	ToolOutcome execute(ToolContext context, Map<String, String> arguments);

	/** Tools never write. The registry refuses to start with a tool that says otherwise. */
	default boolean readOnly() {
		return true;
	}

	/** One accepted argument: its value must match the whole pattern. */
	record ArgumentRule(Pattern pattern, boolean required) {

		public static ArgumentRule required(String regex) {
			return new ArgumentRule(Pattern.compile(regex), true);
		}

		public static ArgumentRule optional(String regex) {
			return new ArgumentRule(Pattern.compile(regex), false);
		}

	}

}
