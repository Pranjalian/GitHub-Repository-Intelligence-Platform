package com.repointelligence.agent.tools;

import com.repointelligence.report.api.ConsolidatedReportDTO;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * The scope every tool call runs in. It is fixed when the investigation starts: the repository, the snapshot
 * (commit) and the analysis run that were confirmed then. Arguments can never widen it.
 *
 * @param report the consolidated report of the pinned analysis run, loaded once and shared by the tools
 */
public record ToolContext(UUID repositoryId, UUID snapshotId, UUID analysisRunId, String owner, String repo,
		String commitSha, Supplier<ConsolidatedReportDTO> report) {
}
