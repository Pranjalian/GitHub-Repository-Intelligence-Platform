package com.repointelligence.agent.api;

import com.repointelligence.agent.application.InvestigationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Read-only agentic investigations of one snapshot (MVP 6). */
@Tag(name = "Investigations", description = "Controlled, read-only multi-step investigations with an audit trail (MVP 6).")
@RestController
public class InvestigationController {

	private final InvestigationService service;

	public InvestigationController(InvestigationService service) {
		this.service = service;
	}

	@Operation(summary = "Investigation types and their configured budgets",
			description = "The budgets are the configured caps (AI calls, tokens, tool invocations, wall-clock time), not estimates.")
	@GetMapping("/api/v1/investigations/types")
	public List<InvestigationTypeDTO> types() {
		return service.types();
	}

	@Operation(summary = "Start an investigation of a snapshot",
			description = "Queues a read-only investigation of the snapshot's latest completed analysis and returns 202 with its id. "
					+ "Poll GET /api/v1/investigations/{id}. 404 when the snapshot does not belong to the repository or has no completed "
					+ "analysis; 409 when one is already running for the snapshot; 429 when the queue is full. Works without AI: the "
					+ "report is then a deterministic prioritised summary.")
	@PostMapping("/api/v1/repositories/{repositoryId}/snapshots/{snapshotId}/investigations")
	@ResponseStatus(HttpStatus.ACCEPTED)
	public InvestigationSummaryDTO start(@PathVariable UUID repositoryId, @PathVariable UUID snapshotId,
			@Valid @RequestBody StartInvestigationRequestDTO request) {
		return service.start(repositoryId, snapshotId, request);
	}

	@Operation(summary = "Investigation history of one snapshot", description = "Newest first; only this commit's investigations.")
	@GetMapping("/api/v1/repositories/{repositoryId}/snapshots/{snapshotId}/investigations")
	public List<InvestigationSummaryDTO> history(@PathVariable UUID repositoryId, @PathVariable UUID snapshotId) {
		return service.history(repositoryId, snapshotId);
	}

	@Operation(summary = "Status, progress and report of an investigation",
			description = "chainVerified is recomputed from the stored steps on every read (null while the run is going).")
	@GetMapping("/api/v1/investigations/{id}")
	public InvestigationDTO get(@PathVariable UUID id) {
		return service.get(id);
	}

	@Operation(summary = "Cancel a queued or running investigation",
			description = "The run stops before its next step and keeps a partial report. 409 when it has already ended.")
	@PostMapping("/api/v1/investigations/{id}/cancel")
	@ResponseStatus(HttpStatus.ACCEPTED)
	public InvestigationSummaryDTO cancel(@PathVariable UUID id) {
		return service.cancel(id);
	}

	@Operation(summary = "Paged audit trail",
			description = "Steps with inputs, outputs, evidence and hashes (secret-redacted); filter by role, engine (DETERMINISTIC or AI) or text.")
	@GetMapping("/api/v1/investigations/{id}/steps")
	public AuditPageDTO steps(@PathVariable UUID id, @RequestParam(required = false) String role,
			@RequestParam(required = false) String engine, @RequestParam(required = false) String q,
			@RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "25") @Min(1) @Max(200) int size) {
		return service.audit(id, role, engine, q, page, size);
	}

	@Operation(summary = "Full audit export", description = "format=json (default) or csv: every step, nothing paged.")
	@GetMapping("/api/v1/investigations/{id}/audit")
	public ResponseEntity<?> audit(@PathVariable UUID id, @RequestParam(defaultValue = "json") String format) {
		if ("csv".equalsIgnoreCase(format)) {
			return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"investigation-" + id + "-audit.csv\"")
				.contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
				.body(service.auditCsv(id));
		}
		if (!"json".equalsIgnoreCase(format)) {
			throw new com.repointelligence.common.exception.BadRequestException("format must be json or csv.");
		}
		return ResponseEntity.ok()
			.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"investigation-" + id + "-audit.json\"")
			.contentType(MediaType.APPLICATION_JSON)
			.body(service.auditJson(id));
	}

}
