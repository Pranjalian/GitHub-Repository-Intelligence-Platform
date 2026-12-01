package com.repointelligence.report.email;

import com.repointelligence.common.exception.BadRequestException;
import com.repointelligence.common.exception.UpstreamUnavailableException;
import com.repointelligence.common.model.AnalysisCategory;
import com.repointelligence.common.model.Severity;
import com.repointelligence.report.application.ReportService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.json.JsonMapper;

/** Emails the SARIF export of a snapshot (the same file, with the same filters, as the download). */
public class SarifEmailService {

	private static final Logger log = LoggerFactory.getLogger(SarifEmailService.class);

	private static final JsonMapper JSON = JsonMapper.builder().build();

	static final String MIME_TYPE = "application/sarif+json";

	static final int MAX_NOTE_CHARS = 1000;

	private final ReportService reports;

	private final MailSender mail;

	private final RecipientPolicy policy;

	private final SendThrottle throttle;

	private final SarifEmailProperties properties;

	public SarifEmailService(ReportService reports, MailSender mail, RecipientPolicy policy, SendThrottle throttle,
			SarifEmailProperties properties) {
		this.reports = reports;
		this.mail = mail;
		this.policy = policy;
		this.throttle = throttle;
		this.properties = properties;
	}

	public boolean available() {
		return properties.ready();
	}

	public int maxRecipients() {
		return properties.maxRecipients();
	}

	/** What was sent: the normalised recipients, the number of findings in the file, its name and the Gmail message id. */
	public record Result(List<String> recipients, int findingCount, String fileName, String messageId) {
	}

	public Result send(UUID repositoryId, UUID snapshotId, List<String> to, String note, AnalysisCategory category,
			Severity severity, String module, String file, String analyzer, String q, String sort, String owasp) {
		if (!properties.ready()) {
			throw new UpstreamUnavailableException(HttpStatus.SERVICE_UNAVAILABLE,
					"Emailing reports is not set up on this server.");
		}
		List<String> recipients = policy.check(to);
		ReportService.SarifExport export = reports.exportSarif(repositoryId, snapshotId, category, severity, module,
				file, analyzer, q, sort, owasp);
		byte[] bytes = JSON.writeValueAsBytes(export.log());
		if (bytes.length > properties.maxAttachmentBytes()) {
			throw new BadRequestException("The report is " + (bytes.length / 1024 / 1024 + 1) + " MB, over the "
					+ properties.maxAttachmentBytes() / 1024 / 1024 + " MB email limit. Narrow the filters and try again.");
		}
		boolean filtered = category != null || severity != null || module != null || file != null || analyzer != null
				|| q != null || owasp != null;
		throttle.acquire();
		MailSender.Receipt receipt;
		try {
			receipt = mail.send(new MailSender.Message(recipients, subject(export), body(export, filtered, note),
					export.fileName(), MIME_TYPE, bytes));
		}
		catch (MailDeliveryException ex) {
			log.warn("Emailing the SARIF report failed: {}", ex.getMessage());
			throw new UpstreamUnavailableException("The report could not be emailed. Try again, or download it instead.");
		}
		log.info("SARIF report emailed: {} recipient(s), {} finding(s), {} bytes", recipients.size(),
				export.findingCount(), bytes.length);
		return new Result(recipients, export.findingCount(), export.fileName(), receipt.messageId());
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> provenance(ReportService.SarifExport export) {
		List<Map<String, Object>> runs = (List<Map<String, Object>>) export.log().get("runs");
		List<Map<String, Object>> provenance = (List<Map<String, Object>>) runs.get(0).get("versionControlProvenance");
		return provenance.get(0);
	}

	static String subject(ReportService.SarifExport export) {
		String name = export.fileName().replaceAll("\\.sarif$", "");
		return clean("SARIF report: " + name + " (" + export.findingCount() + " finding"
				+ (export.findingCount() == 1 ? "" : "s") + ")", 200);
	}

	static String body(ReportService.SarifExport export, boolean filtered, String note) {
		Map<String, Object> source = provenance(export);
		StringBuilder text = new StringBuilder();
		text.append("Findings report for ").append(clean(String.valueOf(source.get("repositoryUri")), 300)).append('\n');
		text.append("Commit: ").append(clean(String.valueOf(source.get("revisionId")), 64)).append('\n');
		text.append("Findings in the attached file: ").append(export.findingCount());
		text.append(filtered ? " (only those matching the filters chosen when sending)" : "").append("\n\n");
		text.append("The attached file is SARIF 2.1.0. GitHub code scanning and most IDEs can open it.\n");
		if (note != null && !note.isBlank()) {
			String trimmed = note.strip();
			text.append("\nNote from the sender:\n")
				.append(trimmed.length() > MAX_NOTE_CHARS ? trimmed.substring(0, MAX_NOTE_CHARS) : trimmed)
				.append('\n');
		}
		text.append("\nSent by Repository Intelligence Platform.\n");
		return text.toString().replaceAll("[\\p{Cntrl}&&[^\\n]]", " ");
	}

	/** One line, no control characters, bounded. */
	private static String clean(String value, int max) {
		String line = value.replaceAll("\\p{Cntrl}", " ").strip();
		return line.length() > max ? line.substring(0, max) : line;
	}

}
