package com.repointelligence.analysis.api;

import com.repointelligence.common.model.RunStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Status of one analysis run. {@code phase} is QUEUED, INGESTING, DETECTING (technology detection),
 * ANALYZING (analyzers running) or FINISHED; {@code executions} lists each detector and analyzer with its
 * own status, so a failure in one is visible without hiding the others.
 */
public record AnalysisRunDTO(UUID runId, UUID repositoryId, UUID snapshotId, String commitSha, RunStatus status,
		String failureReason, Instant retryAfter, Instant requestedAt, Instant startedAt, Instant completedAt,
		String phase, List<ExecutionDTO> executions, PlanDTO plan) {

	/**
	 * What the run is going to do. {@code detectors} are the technology detectors that always run first, known from the
	 * start. {@code analyzers} are the analyzers that apply to this repository (including those that turned out to be
	 * unavailable or not configured); they are decided once detection has finished, so {@code resolved} is false and the
	 * list is empty until then, and from then on its size is the exact total for a true percentage.
	 */
	public record PlanDTO(boolean resolved, List<String> detectors, List<String> analyzers) {
	}

}
