package com.repointelligence.agent.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.repointelligence.agent.domain.SpecialistRole;
import com.repointelligence.agent.tools.AgentTool;
import com.repointelligence.agent.tools.AgentToolRegistry;
import com.repointelligence.agent.tools.ToolContext;
import com.repointelligence.agent.tools.ToolOutcome;
import com.repointelligence.agent.tools.ToolRejectedException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AgentToolRegistryTests {

	private static final List<String> ALL = List.of("scope.confirm", "report.overview", "findings.list", "findings.for-file",
			"dependencies.vulnerable", "architecture.report", "tests.report", "impact.analyze", "search.symbol", "files.docs",
			"source.excerpt");

	private static AgentToolRegistry registry() {
		return new AgentToolRegistry(ALL.stream().map(id -> (AgentTool) new Stub(id, true)).toList());
	}

	@Test
	void aRoleMayOnlyCallItsOwnTools() {
		AgentToolRegistry registry = registry();

		assertThat(registry.authorize(SpecialistRole.SECURITY, "dependencies.vulnerable", Map.of())).isNotNull();
		assertThatThrownBy(() -> registry.authorize(SpecialistRole.CODE_QUALITY, "dependencies.vulnerable", Map.of()))
			.isInstanceOf(ToolRejectedException.class)
			.hasMessageContaining("not allowed");
		assertThatThrownBy(() -> registry.authorize(SpecialistRole.SECURITY, "source.excerpt", Map.of()))
			.isInstanceOf(ToolRejectedException.class);
	}

	@Test
	void anUnknownToolIsRefusedWhateverItIsCalled() {
		AgentToolRegistry registry = registry();

		for (String name : List.of("write_file", "shell.exec", "git.push", "../etc/passwd", "", "findings.list; rm -rf /")) {
			assertThatThrownBy(() -> registry.authorize(SpecialistRole.SECURITY, name, Map.of()))
				.as(name)
				.isInstanceOf(ToolRejectedException.class);
		}
	}

	@Test
	void argumentsAreValidatedAgainstTheToolsOwnRules() {
		AgentToolRegistry registry = registry();

		assertThat(registry.authorize(SpecialistRole.SECURITY, "findings.for-file", Map.of("filePath", "src/main/App.java")))
			.isNotNull();
		assertThatThrownBy(() -> registry.authorize(SpecialistRole.SECURITY, "findings.for-file", Map.of("filePath", "../../secret")))
			.isInstanceOf(ToolRejectedException.class);
		assertThatThrownBy(() -> registry.authorize(SpecialistRole.SECURITY, "findings.for-file", Map.of("filePath", "a b;c")))
			.isInstanceOf(ToolRejectedException.class);
		assertThatThrownBy(() -> registry.authorize(SpecialistRole.SECURITY, "findings.for-file", Map.of()))
			.isInstanceOf(ToolRejectedException.class)
			.hasMessageContaining("needs");
		assertThatThrownBy(() -> registry.authorize(SpecialistRole.SECURITY, "findings.for-file",
				Map.of("filePath", "a.java", "snapshotId", "x")))
			.isInstanceOf(ToolRejectedException.class)
			.hasMessageContaining("takes no argument");
	}

	@Test
	void aToolThatIsNotReadOnlyStopsTheApplicationFromStarting() {
		assertThatThrownBy(() -> new AgentToolRegistry(List.of(new Stub("scope.confirm", false))))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("not read-only");
	}

	@Test
	void everyAllowlistedToolMustExist() {
		assertThatThrownBy(() -> new AgentToolRegistry(List.of(new Stub("scope.confirm", true))))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("not registered");
	}

	@Test
	void onlyLookupsMayBeProposedAsFollowUps() {
		assertThat(AgentToolRegistry.FOLLOW_UP_TOOLS).containsExactlyInAnyOrder("findings.for-file", "search.symbol");
	}

	private record Stub(String id, boolean readOnly) implements AgentTool {

		@Override
		public String description() {
			return id;
		}

		@Override
		public Map<String, ArgumentRule> arguments() {
			return "findings.for-file".equals(id) ? Map.of("filePath", ArgumentRule.required(com.repointelligence.agent.tools.ReadTools.PATH)) : Map.of();
		}

		@Override
		public ToolOutcome execute(ToolContext context, Map<String, String> arguments) {
			return ToolOutcome.of(null, "", List.of());
		}

	}

}
