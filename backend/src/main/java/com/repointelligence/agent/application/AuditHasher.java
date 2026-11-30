package com.repointelligence.agent.application;

import com.repointelligence.agent.domain.AgentRun;
import com.repointelligence.agent.domain.AgentStep;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The audit hash chain. {@code record_hash = SHA-256(canonical JSON of the step + "\n" + previous record hash)};
 * the first step chains to {@link #GENESIS}. When a run ends, {@code ledger_hash} commits to the run's identity,
 * its counters and its last step hash, so removing or editing a step, or editing the run's counters, is
 * detected when the trail is verified. This is tamper evidence for someone who edits the database but not
 * the code: an attacker who can rewrite every row and recompute every hash is not stopped (there is no
 * signing key), and the text says "hash chain", never "Merkle root" or "signed".
 */
public final class AuditHasher {

	public static final String GENESIS = "0".repeat(64);

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private AuditHasher() {
	}

	/** Timestamps are stored with microsecond precision; hashing uses the same precision. */
	public static Instant storedPrecision(Instant instant) {
		return instant.truncatedTo(ChronoUnit.MICROS);
	}

	public static String recordHash(AgentStep.Content content, String prevHash) {
		return sha256(canonicalStep(content) + "\n" + prevHash);
	}

	/** Canonical JSON of a step: keys sorted at every level, JSON texts re-parsed so formatting never matters. */
	static String canonicalStep(AgentStep.Content c) {
		ObjectNode node = JSON.createObjectNode();
		node.put("runId", c.runId().toString());
		node.put("ordinal", c.ordinal());
		node.put("role", c.role().name());
		node.put("toolId", c.toolId());
		node.put("engine", c.engine().name());
		node.put("status", c.status().name());
		node.put("writeAction", c.writeAction());
		Instant at = storedPrecision(c.startedAt());
		node.put("startedAtMicros", at.getEpochSecond() * 1_000_000L + at.getNano() / 1_000);
		node.put("durationMs", c.durationMs());
		node.set("inputs", parse(c.inputsJson()));
		node.set("output", parse(c.outputJson()));
		node.put("outputText", c.outputText());
		node.set("evidence", parse(c.evidenceJson()));
		node.set("warnings", parse(c.warningsJson()));
		node.set("ai", c.aiJson() == null ? JSON.nullNode() : parse(c.aiJson()));
		node.put("inputTokens", c.inputTokens());
		node.put("outputTokens", c.outputTokens());
		node.put("tokensEstimated", c.tokensEstimated());
		StringBuilder out = new StringBuilder();
		write(node, out);
		return out.toString();
	}

	public static String ledgerHash(AgentRun run, int stepCount, String lastStepHash) {
		return sha256("ledger.v1\n" + run.getId() + "\n" + run.getRepositoryId() + "\n" + run.getSnapshotId() + "\n"
				+ run.getType() + "\n" + run.getStatus() + "\n" + run.isPartial() + "\n" + stepCount + "\n"
				+ run.getAiCalls() + "\n" + run.getTokensUsed() + "\n" + run.getToolInvocations() + "\n" + lastStepHash);
	}

	/**
	 * True when every step's hash matches its content and its predecessor, and the ledger hash matches the run
	 * and the last step. Null when the run has no ledger hash yet (it has not ended).
	 */
	public static Boolean verify(AgentRun run, List<AgentStep> steps) {
		if (run.getLedgerHash() == null) {
			return null;
		}
		List<AgentStep> ordered = new ArrayList<>(steps);
		ordered.sort(java.util.Comparator.comparingInt(AgentStep::getOrdinal));
		String previous = GENESIS;
		for (AgentStep step : ordered) {
			if (!previous.equals(step.getPrevHash()) || !recordHash(step.content(), previous).equals(step.getRecordHash())) {
				return false;
			}
			previous = step.getRecordHash();
		}
		return ledgerHash(run, ordered.size(), previous).equals(run.getLedgerHash());
	}

	private static JsonNode parse(String json) {
		try {
			return JSON.readTree(json);
		}
		catch (RuntimeException ex) {
			return JSON.getNodeFactory().stringNode(json);
		}
	}

	private static void write(JsonNode node, StringBuilder out) {
		if (node.isObject()) {
			List<String> names = new ArrayList<>(node.propertyNames());
			Collections.sort(names);
			out.append('{');
			boolean first = true;
			for (String name : names) {
				if (!first) {
					out.append(',');
				}
				first = false;
				out.append(JSON.writeValueAsString(name)).append(':');
				write(node.get(name), out);
			}
			out.append('}');
		}
		else if (node.isArray()) {
			out.append('[');
			for (int i = 0; i < node.size(); i++) {
				if (i > 0) {
					out.append(',');
				}
				write(node.get(i), out);
			}
			out.append(']');
		}
		else {
			out.append(JSON.writeValueAsString(node));
		}
	}

	static String sha256(String text) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** Public form for hashing prompts etc. */
	public static String hash(String text) {
		return sha256(text);
	}

}
