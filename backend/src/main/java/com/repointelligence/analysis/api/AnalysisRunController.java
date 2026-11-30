package com.repointelligence.analysis.api;

import com.repointelligence.analysis.application.AnalysisRunService;
import com.repointelligence.analysis.application.RunEventStreamService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Tag(name = "Analysis runs", description = "Progress and cancellation of analysis runs.")
@RestController
@RequestMapping("/api/v1/analysis-runs")
public class AnalysisRunController {

	private final AnalysisRunService service;

	private final RunEventStreamService stream;

	public AnalysisRunController(AnalysisRunService service, RunEventStreamService stream) {
		this.service = service;
		this.stream = stream;
	}

	@Operation(summary = "Status of a run, with the status of every analyzer")
	@GetMapping("/{runId}")
	public AnalysisRunDTO get(@PathVariable UUID runId) {
		return service.get(runId);
	}

	@Operation(summary = "Live log of a run (Server-Sent Events)",
			description = "A redacted, bounded stream of what the run is doing: phases (started, ingested, detected, planned, finished) and one line per analyzer with its status and counts. Never raw process output. Each event's id is its sequence number, so a reconnect with Last-Event-ID (or ?after=) replays what was missed. The stream ends after the finished event. The log is kept in memory only: after a restart an earlier run has just a finished marker.")
	@GetMapping(value = "/{runId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	public ResponseEntity<SseEmitter> events(@PathVariable UUID runId, @RequestParam(required = false) Long after,
			@RequestHeader(name = "Last-Event-ID", required = false) String lastEventId) {
		long from = after != null ? after : parse(lastEventId);
		return ResponseEntity.ok()
			.header("Cache-Control", "no-cache")
			.header("X-Accel-Buffering", "no")
			.body(stream.stream(runId, from));
	}

	private static long parse(String lastEventId) {
		try {
			return lastEventId == null ? 0 : Math.max(0, Long.parseLong(lastEventId.trim()));
		}
		catch (NumberFormatException ex) {
			return 0;
		}
	}

	@Operation(summary = "Cancel a queued or running analysis")
	/** 202: cancellation was requested (a running run ends as CANCELLED shortly after). 409 if it already ended. */
	@PostMapping("/{runId}/cancel")
	public ResponseEntity<AnalysisRunDTO> cancel(@PathVariable UUID runId) {
		return ResponseEntity.status(HttpStatus.ACCEPTED).body(service.cancel(runId));
	}

}
