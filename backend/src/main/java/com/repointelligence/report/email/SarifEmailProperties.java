package com.repointelligence.report.email;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Emailing a SARIF report through the MCP server (Gmail tool, SSE transport). Off by default: nothing is sent and
 * the UI offers no button until {@code enabled} is true and the MCP address and key are set.
 *
 * <p>
 * Recipients are restricted, because the mail leaves from the operator's own Gmail account: an address is accepted
 * when the part before the {@code @} contains one of {@code allowedNameWords} (case-insensitive), or when the whole
 * address is listed in {@code allowedAddresses}. Prefer {@code allowedAddresses} once the recipients are known.
 */
@Validated
@ConfigurationProperties("sarif-email")
public record SarifEmailProperties(
		@DefaultValue("false") boolean enabled,
		/** The MCP server's SSE address, for example https://my-mcp.up.railway.app/sse. */
		@DefaultValue("") String mcpUrl,
		/** Sent as the x-api-key header. Never logged. */
		@DefaultValue("") String apiKey,
		/** Words the part before the @ of a recipient may contain. */
		@DefaultValue({ "brahma", "saksham", "akansha" }) List<String> allowedNameWords,
		/** Exact addresses that are always allowed. */
		@DefaultValue List<String> allowedAddresses,
		@Min(1) @Max(10) @DefaultValue("3") int maxRecipients,
		/** Largest SARIF file that is attached (bytes of JSON). */
		@Min(1024) @DefaultValue("8388608") int maxAttachmentBytes,
		@NotNull @DefaultValue("PT30S") Duration timeout,
		/** Sends allowed per hour, in total (one operator, one Gmail account). */
		@Min(1) @Max(1000) @DefaultValue("20") int maxSendsPerHour,
		/** https is required unless this is switched off (tests against a local stub). */
		@DefaultValue("true") boolean requireHttps) {

	/** True when the feature is switched on and fully configured. */
	public boolean ready() {
		return enabled && mcpUrl != null && !mcpUrl.isBlank() && apiKey != null && !apiKey.isBlank();
	}

	/** Never includes the key. */
	@Override
	public String toString() {
		return "SarifEmailProperties[enabled=" + enabled + ", mcpUrl=" + mcpUrl + ", apiKey="
				+ (apiKey == null || apiKey.isBlank() ? "<none>" : "***") + "]";
	}

}
