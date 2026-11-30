package com.repointelligence.agent.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.repointelligence.agent.domain.AgentRun;
import com.repointelligence.agent.domain.AgentRunStatus;
import com.repointelligence.agent.domain.AgentStep;
import com.repointelligence.agent.domain.AgentStepStatus;
import com.repointelligence.agent.domain.InvestigationType;
import com.repointelligence.agent.domain.SpecialistRole;
import com.repointelligence.agent.domain.StepEngine;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AuditHasherTests {

	private static final UUID RUN = UUID.randomUUID();

	private static final Instant AT = Instant.parse("2026-01-02T03:04:05.123456789Z");

	@Test
	void aChainOfStepsAndItsLedgerVerify() {
		AgentRun run = finishedRun(chain(3));

		assertThat(AuditHasher.verify(run, chain(3))).isTrue();
	}

	@Test
	void formattingOfTheStoredJsonDoesNotChangeTheHash() {
		AgentStep.Content a = content(1, "{\"b\":1,\"a\":[1,2]}", "plain");
		AgentStep.Content b = content(1, "{ \"a\" : [1, 2], \"b\" : 1 }", "plain");

		assertThat(AuditHasher.recordHash(a, AuditHasher.GENESIS)).isEqualTo(AuditHasher.recordHash(b, AuditHasher.GENESIS));
	}

	@Test
	void editingOneStoredStepBreaksTheChain() {
		List<AgentStep> steps = chain(3);
		AgentRun run = finishedRun(steps);
		AgentStep original = steps.get(1);
		AgentStep.Content tampered = new AgentStep.Content(RUN, 2, original.getRole(), original.getToolId(), original.getEngine(),
				original.getStatus(), false, original.getStartedAt(), original.getDurationMs(), original.getInputsJson(),
				"{\"result\":\"changed\"}", original.getOutputText(), original.getEvidenceJson(), original.getWarningsJson(),
				null, null, null, false);
		steps.set(1, new AgentStep(tampered, original.getPrevHash(), original.getRecordHash()));

		assertThat(AuditHasher.verify(run, steps)).isFalse();
	}

	@Test
	void removingAStepBreaksTheChainOrTheLedger() {
		List<AgentStep> steps = chain(3);
		AgentRun run = finishedRun(steps);

		List<AgentStep> middleGone = new ArrayList<>(steps);
		middleGone.remove(1);
		List<AgentStep> lastGone = new ArrayList<>(steps);
		lastGone.remove(2);

		assertThat(AuditHasher.verify(run, middleGone)).isFalse();
		assertThat(AuditHasher.verify(run, lastGone)).isFalse();
	}

	@Test
	void editingTheRunsCountersBreaksTheLedger() {
		List<AgentStep> steps = chain(2);
		AgentRun run = finishedRun(steps);
		run.progress(2, 99, 0, 0, false, null, null);

		assertThat(AuditHasher.verify(run, steps)).isFalse();
	}

	@Test
	void aRunWithoutALedgerHashHasNothingToVerifyYet() {
		AgentRun run = new AgentRun(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), InvestigationType.TOP_RISKS, AT,
				null, true, 1, 1, 1, 1000);

		assertThat(AuditHasher.verify(run, List.of())).isNull();
	}

	private static List<AgentStep> chain(int count) {
		List<AgentStep> steps = new ArrayList<>();
		String prev = AuditHasher.GENESIS;
		for (int i = 1; i <= count; i++) {
			AgentStep.Content content = content(i, "{\"n\":" + i + "}", "step " + i);
			String hash = AuditHasher.recordHash(content, prev);
			steps.add(new AgentStep(content, prev, hash));
			prev = hash;
		}
		return steps;
	}

	private static AgentStep.Content content(int ordinal, String output, String text) {
		return new AgentStep.Content(RUN, ordinal, SpecialistRole.SECURITY, "findings.list", StepEngine.DETERMINISTIC,
				AgentStepStatus.SUCCESS, false, AT, 12, "{\"category\":\"SECURITY\"}", output, text, "[]", "[]", null, null, null,
				false);
	}

	private static AgentRun finishedRun(List<AgentStep> steps) {
		AgentRun run = new AgentRun(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), InvestigationType.TOP_RISKS, AT,
				null, true, 5, 1000, 10, 1000);
		run.progress(steps.size(), 1, 2, 300, false, null, null);
		run.finish(AgentRunStatus.COMPLETED, AT, false, null, null, "{}", null);
		run.seal(AuditHasher.ledgerHash(run, steps.size(), steps.get(steps.size() - 1).getRecordHash()));
		return run;
	}

}
