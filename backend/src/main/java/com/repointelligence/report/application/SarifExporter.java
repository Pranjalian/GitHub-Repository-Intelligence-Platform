package com.repointelligence.report.application;

import com.repointelligence.common.model.AnalysisCategory;
import com.repointelligence.common.model.Severity;
import com.repointelligence.report.api.FindingDTO;
import com.repointelligence.report.api.FindingTagsDTO;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds a SARIF 2.1.0 log (the OASIS standard for static analysis results, read by GitHub code scanning and most
 * IDEs) from a snapshot's findings. Only data the platform already stores and shows is exported: title,
 * description, location, severity, rule id, fingerprint and the CWE/OWASP tags mapped by {@link SecurityTaxonomy}.
 * Evidence excerpts are not exported (they can contain code), and the location points at the repository path at
 * the analysed commit, never at a branch.
 */
public final class SarifExporter {

	public static final String SCHEMA = "https://json.schemastore.org/sarif-2.1.0.json";

	public static final String VERSION = "2.1.0";

	private SarifExporter() {
	}

	/** SARIF result level: CRITICAL and HIGH are errors, MEDIUM a warning, LOW and INFO notes. */
	public static String level(Severity severity) {
		return switch (severity) {
			case CRITICAL, HIGH -> "error";
			case MEDIUM -> "warning";
			case LOW, INFO -> "note";
		};
	}

	/** GitHub's {@code security-severity} scale (0.0-10.0), so findings sort the way the dashboard ranks them. */
	public static String securitySeverity(Severity severity) {
		return switch (severity) {
			case CRITICAL -> "9.5";
			case HIGH -> "8.0";
			case MEDIUM -> "5.5";
			case LOW -> "3.0";
			case INFO -> "0.5";
		};
	}

	public static Map<String, Object> toSarif(List<FindingDTO> findings, String repositoryUrl, String commitSha,
			String toolVersion) {
		Map<String, Map<String, Object>> rules = new LinkedHashMap<>();
		Map<String, Integer> ruleIndex = new LinkedHashMap<>();
		Map<String, Severity> worst = new LinkedHashMap<>();
		List<Object> results = new ArrayList<>();
		for (FindingDTO f : findings) {
			if (!rules.containsKey(f.ruleId())) {
				ruleIndex.put(f.ruleId(), rules.size());
				rules.put(f.ruleId(), rule(f));
			}
			worst.merge(f.ruleId(), f.severity(), (a, b) -> a.ordinal() <= b.ordinal() ? a : b);
			results.add(result(f, ruleIndex.get(f.ruleId())));
		}
		// GitHub code scanning reads "security-severity" from the RULE, and only for security rules
		for (FindingDTO f : findings) {
			if (f.category() == AnalysisCategory.SECURITY) {
				@SuppressWarnings("unchecked")
				Map<String, Object> properties = (Map<String, Object>) rules.get(f.ruleId()).get("properties");
				properties.put("security-severity", securitySeverity(worst.get(f.ruleId())));
			}
		}
		Map<String, Object> driver = new LinkedHashMap<>();
		driver.put("name", "Repository Intelligence Platform");
		driver.put("version", toolVersion);
		driver.put("rules", new ArrayList<>(rules.values()));
		Map<String, Object> provenance = new LinkedHashMap<>();
		provenance.put("repositoryUri", repositoryUrl);
		provenance.put("revisionId", commitSha);
		Map<String, Object> run = new LinkedHashMap<>();
		run.put("tool", Map.of("driver", driver));
		run.put("versionControlProvenance", List.of(provenance));
		run.put("results", results);
		Map<String, Object> log = new LinkedHashMap<>();
		log.put("$schema", SCHEMA);
		log.put("version", VERSION);
		log.put("runs", List.of(run));
		return log;
	}

	private static Map<String, Object> rule(FindingDTO f) {
		Map<String, Object> rule = new LinkedHashMap<>();
		rule.put("id", f.ruleId());
		rule.put("name", f.ruleId());
		// the rule's own name: a finding's title is about one place in the code and would mislead on the rule
		rule.put("shortDescription", Map.of("text", f.ruleId()));
		if (f.suggestedNextStep() != null) {
			rule.put("help", Map.of("text", f.suggestedNextStep()));
		}
		Map<String, Object> properties = new LinkedHashMap<>();
		List<String> tags = new ArrayList<>(tags(f.tags()));
		if (f.category() == AnalysisCategory.SECURITY) {
			tags.add(0, "security");
		}
		if (!tags.isEmpty()) {
			properties.put("tags", tags);
		}
		rule.put("properties", properties);
		return rule;
	}

	/** SARIF tag strings: the CWE id as GitHub spells it ({@code external/cwe/cwe-89}), then the OWASP category. */
	private static List<String> tags(FindingTagsDTO tags) {
		List<String> out = new ArrayList<>();
		if (tags == null) {
			return out;
		}
		for (String cwe : tags.cwe()) {
			out.add("external/cwe/" + cwe.toLowerCase(java.util.Locale.ROOT));
		}
		out.addAll(tags.owasp());
		return out;
	}

	private static Map<String, Object> result(FindingDTO f, int ruleIndex) {
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("ruleId", f.ruleId());
		result.put("ruleIndex", ruleIndex);
		result.put("level", level(f.severity()));
		String title = f.title().strip();
		String text = f.description() == null || f.description().isBlank() ? title
				: title + (title.endsWith(".") ? " " : ". ") + f.description().strip();
		result.put("message", Map.of("text", text));
		if (f.filePath() != null) {
			Map<String, Object> physical = new LinkedHashMap<>();
			physical.put("artifactLocation", Map.of("uri", f.filePath()));
			if (f.startLine() != null) {
				Map<String, Object> region = new LinkedHashMap<>();
				region.put("startLine", f.startLine());
				if (f.endLine() != null && f.endLine() >= f.startLine()) {
					region.put("endLine", f.endLine());
				}
				physical.put("region", region);
			}
			result.put("locations", List.of(Map.of("physicalLocation", physical)));
		}
		if (f.fingerprint() != null) {
			result.put("partialFingerprints", Map.of("repointel/v1", f.fingerprint()));
		}
		Map<String, Object> properties = new LinkedHashMap<>();
		properties.put("severity", f.severity().name());
		properties.put("confidence", f.confidence().name());
		properties.put("category", f.category().name());
		properties.put("analyzer", f.analyzerId());
		if (!tags(f.tags()).isEmpty()) {
			properties.put("tags", tags(f.tags()));
		}
		result.put("properties", properties);
		return result;
	}

}
