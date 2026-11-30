package com.repointelligence.agent.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.repointelligence.agent.AgentProperties;
import com.repointelligence.agent.api.InvestigationReportDTO.Criterion;
import com.repointelligence.agent.api.InvestigationReportDTO.PriorityItem;
import com.repointelligence.agent.domain.SpecialistRole;
import com.repointelligence.agent.tools.ToolData.ArchitectureData;
import com.repointelligence.agent.tools.ToolData.ImpactData;
import com.repointelligence.common.model.AnalysisCategory;
import com.repointelligence.common.model.Confidence;
import com.repointelligence.common.model.Severity;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RiskCorrelatorTests {

	private final RiskCorrelator correlator = new RiskCorrelator(new AgentProperties(null, 2, 10, 300, 10, 3, 3, 40));

	@Test
	void theSameIssueSeenByTwoSpecialistsIsOneRiskWithBothRoles() {
		Signal quality = signal(SpecialistRole.CODE_QUALITY, "PMD", "Rule", "A.java", 10, Severity.MEDIUM, "fp1");
		Signal performance = signal(SpecialistRole.PERFORMANCE, "agent-performance", "Rule", "A.java", 10, Severity.HIGH, "fp1");

		List<PriorityItem> ranked = correlator.rank(List.of(quality, performance), new RunContext.Facts());

		assertThat(ranked).hasSize(1);
		assertThat(ranked.get(0).severity()).isEqualTo(Severity.HIGH);
		assertThat(ranked.get(0).area()).isEqualTo("Code Quality");
		assertThat(ranked.get(0).alsoFlaggedBy()).containsExactly("Performance");
		assertThat(ranked.get(0).evidence().analyzers()).containsExactly("PMD", "agent-performance");
	}

	@Test
	void repeatsOfOneRuleInOneFileAreGroupedAndCounted() {
		List<Signal> signals = new ArrayList<>();
		for (int line = 1; line <= 4; line++) {
			signals.add(signal(SpecialistRole.CODE_QUALITY, "PMD", "UnusedPrivateField", "A.java", line, Severity.LOW, "fp" + line));
		}

		List<PriorityItem> ranked = correlator.rank(signals, new RunContext.Facts());

		assertThat(ranked).hasSize(1);
		assertThat(ranked.get(0).evidence().occurrences()).isEqualTo(4);
		assertThat(criterion(ranked.get(0), "recurrence").points()).isEqualTo(6);
		assertThat(ranked.get(0).title()).contains("4 occurrences");
	}

	@Test
	void everyFactorIsVisibleAndTheScoreIsTheirSum() {
		RunContext.Facts facts = new RunContext.Facts();
		facts.architecture = new ArchitectureData(true, "COMPLETED", List.of(), Map.of(), 0, List.of("src/Api.java"), List.of(),
				List.of());
		facts.impact.put("src/Api.java", new ImpactData(true, null, "Api", "src/Api.java", 3, "HIGH", 50, 100, 20, 2, 1, 1,
				List.of(), List.of(), false, null));
		facts.tests = new com.repointelligence.agent.tools.ToolData.TestsData(2, 5, 1, List.of("com.x.Api"), false, "none", null);
		facts.allUntested = List.of("com.x.Api");
		Signal security = signal(SpecialistRole.SECURITY, "secrets", "aws-key", "src/Api.java", 3, Severity.HIGH, "a");
		Signal quality = new Signal(SpecialistRole.CODE_QUALITY, AnalysisCategory.CODE_QUALITY, Severity.LOW, Confidence.DETECTED,
				"Long", null, "NcssCount", "PMD", "src/Api.java", 9, null, "b", null, null, null);

		List<PriorityItem> ranked = correlator.rank(List.of(security, quality), facts);

		PriorityItem top = ranked.get(0);
		assertThat(top.severity()).isEqualTo(Severity.HIGH);
		assertThat(top.criteria()).extracting(Criterion::id)
			.containsExactly("severity", "confidence", "recurrence", "corroboration", "exposure", "blast-radius", "test-gap");
		assertThat(top.score()).isEqualTo(top.criteria().stream().mapToInt(Criterion::points).sum());
		assertThat(criterion(top, "exposure").points()).isEqualTo(10);
		assertThat(criterion(top, "blast-radius").points()).isEqualTo(12);
		assertThat(criterion(top, "test-gap").points()).isEqualTo(5);
		assertThat(criterion(top, "corroboration").points()).isEqualTo(5);
		assertThat(top.score()).isLessThanOrEqualTo(RiskCorrelator.MAX_SCORE);
	}

	@Test
	void factorsThatWereNotEvaluatedScoreNothingAndSaySo() {
		List<PriorityItem> ranked = correlator
			.rank(List.of(signal(SpecialistRole.SECURITY, "secrets", "aws-key", "A.java", 1, Severity.HIGH, "x")), new RunContext.Facts());

		assertThat(criterion(ranked.get(0), "exposure").value()).isEqualTo("not evaluated");
		assertThat(criterion(ranked.get(0), "exposure").points()).isZero();
		assertThat(criterion(ranked.get(0), "blast-radius").value()).isEqualTo("not analyzed");
		assertThat(criterion(ranked.get(0), "test-gap").value()).isEqualTo("not evaluated");
	}

	@Test
	void theRankingIsDeterministicWhateverTheInputOrder() {
		List<Signal> signals = new ArrayList<>();
		for (int i = 0; i < 12; i++) {
			signals.add(signal(SpecialistRole.CODE_QUALITY, "PMD", "Rule" + (i % 3), "F" + (i % 5) + ".java", i, Severity.values()[i % 4],
					"fp" + i));
		}
		List<PriorityItem> first = correlator.rank(signals, new RunContext.Facts());
		List<Signal> shuffled = new ArrayList<>(signals);
		Collections.reverse(shuffled);

		List<PriorityItem> second = correlator.rank(shuffled, new RunContext.Facts());

		assertThat(second).extracting(PriorityItem::title).containsExactlyElementsOf(first.stream().map(PriorityItem::title).toList());
		assertThat(first).extracting(PriorityItem::rank).containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
		for (int i = 1; i < first.size(); i++) {
			assertThat(first.get(i - 1).score()).isGreaterThanOrEqualTo(first.get(i).score());
		}
	}

	@Test
	void theModelNeverPutsAnAbsentSeverityInTheRanking() {
		Signal info = new Signal(SpecialistRole.REPOSITORY, AnalysisCategory.STRUCTURE, null, Confidence.DETECTED, "n/a", null, "r",
				"a", null, null, null, null, null, null, null);

		assertThat(correlator.rank(List.of(info), new RunContext.Facts())).isEmpty();
	}

	private static Criterion criterion(PriorityItem item, String id) {
		return item.criteria().stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
	}

	private static Signal signal(SpecialistRole role, String analyzer, String rule, String file, int line, Severity severity,
			String fingerprint) {
		return new Signal(role, role == SpecialistRole.SECURITY ? AnalysisCategory.SECURITY : AnalysisCategory.CODE_QUALITY,
				severity, Confidence.DETECTED, "Title " + rule, "detail", rule, analyzer, file, line, "https://example/" + file,
				fingerprint, "id-" + fingerprint, null, "evidence");
	}

}
