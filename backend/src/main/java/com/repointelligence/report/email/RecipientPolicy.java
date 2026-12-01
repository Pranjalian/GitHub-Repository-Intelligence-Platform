package com.repointelligence.report.email;

import com.repointelligence.common.exception.BadRequestException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Decides who a report may be emailed to. The mail is sent from the operator's own Gmail account, so this is the
 * guard against using it to mail strangers: a recipient is allowed when the part before the {@code @} contains one
 * of the configured words, or the whole address is on the exact list. The domain never grants access.
 */
public final class RecipientPolicy {

	/** Plain addresses only: no display names, no quotes, no comma lists, nothing that could add a header. */
	private static final Pattern ADDRESS = Pattern
		.compile("^[a-z0-9][a-z0-9._%+-]{0,63}@[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$");

	private final List<String> words;

	private final Set<String> exact;

	private final int maxRecipients;

	public RecipientPolicy(SarifEmailProperties properties) {
		this.words = properties.allowedNameWords().stream().map(w -> w.trim().toLowerCase(Locale.ROOT)).filter(w -> !w.isEmpty()).toList();
		this.exact = new LinkedHashSet<>();
		properties.allowedAddresses().forEach(a -> exact.add(a.trim().toLowerCase(Locale.ROOT)));
		this.maxRecipients = properties.maxRecipients();
	}

	/** Normalised (trimmed, lower case, de-duplicated) recipients, or {@link BadRequestException} naming the problem. */
	public List<String> check(List<String> requested) {
		if (requested == null || requested.isEmpty()) {
			throw new BadRequestException("Enter at least one email address.");
		}
		Set<String> unique = new LinkedHashSet<>();
		for (String raw : requested) {
			unique.add(raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT));
		}
		if (unique.size() > maxRecipients) {
			throw new BadRequestException("At most " + maxRecipients + " recipients per email.");
		}
		List<String> refused = new ArrayList<>();
		for (String address : unique) {
			if (!ADDRESS.matcher(address).matches() || address.length() > 254) {
				throw new BadRequestException("\"" + printable(address) + "\" is not a valid email address.");
			}
			if (!allowed(address)) {
				refused.add(address);
			}
		}
		if (!refused.isEmpty()) {
			throw new BadRequestException("Reports can only be emailed to approved recipients. Not approved: "
					+ String.join(", ", refused) + ".");
		}
		return List.copyOf(unique);
	}

	boolean allowed(String address) {
		if (exact.contains(address)) {
			return true;
		}
		String local = address.substring(0, address.lastIndexOf('@'));
		return words.stream().anyMatch(local::contains);
	}

	private static String printable(String value) {
		String clean = value.replaceAll("[^\\x20-\\x7E]", "?");
		return clean.length() > 60 ? clean.substring(0, 60) + "…" : clean;
	}

}
