package com.repointelligence.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.repointelligence.support.E2eTestBase;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The run exposes its plan: detectors from the start, and the analyzers that apply once detection decided. */
class AnalysisPlanE2eTests extends E2eTestBase {

	@Test
	void aFinishedRunListsItsDetectorsAndExactlyTheAnalyzersThatHaveExecutionRows() throws Exception {
		Analysis analysis = analyze("acme", "shop", "a1".repeat(20), fixture("spring-boot-architecture").build());

		List<String> detectors = JsonPath.read(analysis.runJson(), "$.plan.detectors");
		List<String> analyzers = JsonPath.read(analysis.runJson(), "$.plan.analyzers");
		List<String> fromRows = JsonPath.read(analysis.runJson(), "$.executions[?(@.category != 'TECHNOLOGY')].analyzerId");

		assertThat((Boolean) JsonPath.read(analysis.runJson(), "$.plan.resolved")).isTrue();
		assertThat(detectors).isNotEmpty();
		assertThat(analyzers).isNotEmpty().containsExactlyElementsOf(fromRows);
	}

}
