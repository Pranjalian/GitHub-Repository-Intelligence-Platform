package com.repointelligence.agent.tools;

import com.repointelligence.agent.domain.SpecialistRole;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * The only way a tool is run. Authorisation is decided here, in code: a role may call only the tools listed for
 * it below, every argument must be one the tool declares and match its pattern, and a tool that is not read-only
 * stops the application from starting. Nothing a model writes can add a tool, a role or an argument: a model's
 * proposal is just a candidate that goes through {@link #authorize} like any other call and is refused when it
 * does not fit.
 */
@Component
public class AgentToolRegistry {

	/** Tools the model may propose as follow-ups (a subset of what the role itself may call). */
	public static final Set<String> FOLLOW_UP_TOOLS = Set.of("findings.for-file", "search.symbol");

	private static final Map<SpecialistRole, Set<String>> ALLOWED = new EnumMap<>(SpecialistRole.class);

	static {
		ALLOWED.put(SpecialistRole.ORCHESTRATOR, Set.of("scope.confirm", "report.overview", "source.excerpt"));
		ALLOWED.put(SpecialistRole.REPOSITORY, Set.of("report.overview", "search.symbol"));
		ALLOWED.put(SpecialistRole.ARCHITECTURE,
				Set.of("architecture.report", "findings.list", "findings.for-file", "search.symbol"));
		ALLOWED.put(SpecialistRole.CODE_QUALITY, Set.of("findings.list", "findings.for-file", "search.symbol"));
		ALLOWED.put(SpecialistRole.SECURITY,
				Set.of("findings.list", "findings.for-file", "dependencies.vulnerable", "search.symbol"));
		ALLOWED.put(SpecialistRole.PERFORMANCE,
				Set.of("findings.list", "findings.for-file", "architecture.report", "search.symbol"));
		ALLOWED.put(SpecialistRole.IMPACT, Set.of("impact.analyze", "findings.for-file", "search.symbol"));
		ALLOWED.put(SpecialistRole.TEST, Set.of("tests.report", "findings.list", "findings.for-file", "search.symbol"));
		ALLOWED.put(SpecialistRole.DOCUMENTATION, Set.of("report.overview", "files.docs", "search.symbol"));
	}

	private final Map<String, AgentTool> tools = new LinkedHashMap<>();

	public AgentToolRegistry(List<AgentTool> all) {
		for (AgentTool tool : all) {
			if (!tool.readOnly()) {
				throw new IllegalStateException("Agent tool " + tool.id() + " is not read-only; investigations never write.");
			}
			tools.put(tool.id(), tool);
		}
		for (Set<String> ids : ALLOWED.values()) {
			for (String id : ids) {
				if (!tools.containsKey(id)) {
					throw new IllegalStateException("Agent tool " + id + " is on an allowlist but not registered.");
				}
			}
		}
	}

	public Set<String> allowed(SpecialistRole role) {
		return ALLOWED.getOrDefault(role, Set.of());
	}

	public List<AgentTool> all() {
		return List.copyOf(tools.values());
	}

	/** The tool for this call, or {@link ToolRejectedException} saying why not. */
	public AgentTool authorize(SpecialistRole role, String toolId, Map<String, String> arguments) {
		AgentTool tool = toolId == null ? null : tools.get(toolId);
		if (tool == null) {
			throw new ToolRejectedException("Unknown tool '" + shorten(toolId) + "': it is not on the allowlist.");
		}
		if (!allowed(role).contains(toolId)) {
			throw new ToolRejectedException("Tool " + toolId + " is not allowed for the " + role.title() + " specialist.");
		}
		Map<String, String> given = arguments == null ? Map.of() : arguments;
		for (String name : given.keySet()) {
			if (!tool.arguments().containsKey(name)) {
				throw new ToolRejectedException("Tool " + toolId + " takes no argument '" + shorten(name) + "'.");
			}
		}
		for (Map.Entry<String, AgentTool.ArgumentRule> rule : tool.arguments().entrySet()) {
			String value = given.get(rule.getKey());
			if (value == null) {
				if (rule.getValue().required()) {
					throw new ToolRejectedException("Tool " + toolId + " needs the argument '" + rule.getKey() + "'.");
				}
				continue;
			}
			if (!rule.getValue().pattern().matcher(value).matches()) {
				throw new ToolRejectedException("Argument '" + rule.getKey() + "' of " + toolId + " has an invalid value.");
			}
		}
		return tool;
	}

	private static String shorten(String text) {
		if (text == null) {
			return "";
		}
		String clean = text.replaceAll("[\\x00-\\x1f\\x7f]", " ");
		return clean.length() > 60 ? clean.substring(0, 60) + "..." : clean;
	}

}
