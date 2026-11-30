package com.repointelligence.agent.domain;

import java.util.List;

/** What an investigation covers. Budgets per type come from {@code agent.types.*}. */
public enum InvestigationType {

	/** A triage: the specialists that produce ranked risks. */
	TOP_RISKS("Top Risks Investigation", "Triage",
			"Ranks the most important risks of this commit across security, architecture, code quality and change "
					+ "impact, with the evidence behind each one and the order to address them.",
			List.of(SpecialistRole.ARCHITECTURE, SpecialistRole.CODE_QUALITY, SpecialistRole.SECURITY,
					SpecialistRole.IMPACT)),
	/** Every specialist. */
	FULL_REVIEW("Full Review Investigation", "Comprehensive",
			"Runs all eight specialists over this commit (structure, architecture, code quality, security, "
					+ "performance signals, impact, tests and documentation) and consolidates them into one report.",
			List.of(SpecialistRole.REPOSITORY, SpecialistRole.ARCHITECTURE, SpecialistRole.CODE_QUALITY,
					SpecialistRole.SECURITY, SpecialistRole.PERFORMANCE, SpecialistRole.IMPACT, SpecialistRole.TEST,
					SpecialistRole.DOCUMENTATION));

	private final String title;

	private final String tag;

	private final String description;

	private final List<SpecialistRole> roles;

	InvestigationType(String title, String tag, String description, List<SpecialistRole> roles) {
		this.title = title;
		this.tag = tag;
		this.description = description;
		this.roles = roles;
	}

	public String title() {
		return title;
	}

	/** Short label of the card ("Triage", "Comprehensive"). */
	public String tag() {
		return tag;
	}

	public String description() {
		return description;
	}

	/** The specialists in the order they run. */
	public List<SpecialistRole> roles() {
		return roles;
	}

}
