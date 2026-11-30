package com.repointelligence.agent.domain;

/**
 * The logical specialist roles of an investigation. A role is a focused piece of workflow code plus an
 * allowlist of read-only tools ({@code AgentToolRegistry}); it is not a separate service or model.
 * {@link #ORCHESTRATOR} owns the steps that are not a specialist's own (scope, correlation, synthesis).
 */
public enum SpecialistRole {

	REPOSITORY(1, "Repository Structure", "Repository"),
	ARCHITECTURE(2, "Architecture", "Arch"),
	CODE_QUALITY(3, "Code Quality", "Quality"),
	SECURITY(4, "Security", "Security"),
	PERFORMANCE(5, "Performance", "Perf"),
	IMPACT(6, "Impact Analysis", "Impact"),
	TEST(7, "Test Coverage", "Test"),
	DOCUMENTATION(8, "Documentation & Spec", "Docs"),
	/** Scope confirmation, correlation, prioritisation and the final synthesis; not one of the eight specialists. */
	ORCHESTRATOR(0, "Orchestrator", "Orchestrator");

	private final int number;

	private final String title;

	private final String shortName;

	SpecialistRole(int number, String title, String shortName) {
		this.number = number;
		this.title = title;
		this.shortName = shortName;
	}

	/** 1..8 for specialists (the number shown in the report), 0 for the orchestrator. */
	public int number() {
		return number;
	}

	public String title() {
		return title;
	}

	public String shortName() {
		return shortName;
	}

	public boolean isSpecialist() {
		return this != ORCHESTRATOR;
	}

}
