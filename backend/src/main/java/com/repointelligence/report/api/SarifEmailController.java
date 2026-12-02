package com.repointelligence.report.api;

import com.repointelligence.common.model.AnalysisCategory;
import com.repointelligence.common.model.Severity;
import com.repointelligence.report.email.SarifEmailService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Email the SARIF export of a snapshot through the MCP server's Gmail tool. */
@Tag(name = "Reports", description = "Commit-scoped report data. Every endpoint names the snapshot it describes.")
@RestController
@RequestMapping("/api/v1")
public class SarifEmailController {

	private final SarifEmailService service;

	public SarifEmailController(SarifEmailService service) {
		this.service = service;
	}

	/** Who to send to; the filters travel as query parameters, exactly like the download. */
	public record SendSarifEmailRequest(@NotEmpty @Size(max = 10) List<@Size(max = 320) String> to,
			@Size(max = 1000) String note) {
	}

	public record SarifEmailResultDTO(List<String> recipients, int findingCount, String fileName, String messageId) {
	}

	public record FeaturesDTO(SarifEmailFeature sarifEmail) {
	}

	public record SarifEmailFeature(boolean enabled, int maxRecipients) {
	}

	@Operation(summary = "Which optional features this server has switched on",
			description = "The UI hides the Email SARIF button unless sarifEmail.enabled is true.")
	@GetMapping("/features")
	public FeaturesDTO features() {
		return new FeaturesDTO(new SarifEmailFeature(service.available(), service.maxRecipients()));
	}

	@Operation(summary = "Email the SARIF export of a snapshot",
			description = "Sends the same file as the SARIF download (same filters) as an attachment, through the MCP server's Gmail tool. Recipients must be approved (see sarif-email.allowed-name-words and allowed-addresses). 503 when not set up, 400 for an unapproved or invalid recipient or an oversized file, 429 over the hourly limit, 502 when the mail server fails.")
	@PostMapping("/repositories/{repositoryId}/snapshots/{snapshotId}/findings/export/email")
	public SarifEmailResultDTO email(@PathVariable UUID repositoryId, @PathVariable UUID snapshotId,
			@Valid @RequestBody SendSarifEmailRequest request, @RequestParam(required = false) AnalysisCategory category,
			@RequestParam(required = false) Severity severity, @RequestParam(required = false) String module,
			@RequestParam(required = false) String file, @RequestParam(required = false) String analyzer,
			@RequestParam(required = false) String q, @RequestParam(required = false) String sort,
			@RequestParam(required = false) String owasp) {
		SarifEmailService.Result result = service.send(repositoryId, snapshotId, request.to(), request.note(), category,
				severity, module, file, analyzer, q, sort, owasp);
		return new SarifEmailResultDTO(result.recipients(), result.findingCount(), result.fileName(),
				result.messageId());
	}

}
