package com.repointelligence.agent.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * One audited step. The JSON columns hold secret-redacted JSON texts; {@link #getRecordHash()} covers all of
 * them and the previous step's hash (see {@code AuditHasher}), so changing any stored byte is detectable.
 */
@Entity
@Table(name = "agent_step")
public class AgentStep {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(name = "run_id", nullable = false, updatable = false)
	private UUID runId;

	@Column(name = "ordinal", nullable = false, updatable = false)
	private int ordinal;

	@Enumerated(EnumType.STRING)
	@Column(name = "role", nullable = false, updatable = false)
	private SpecialistRole role;

	@Column(name = "tool_id", nullable = false, updatable = false)
	private String toolId;

	@Enumerated(EnumType.STRING)
	@Column(name = "engine", nullable = false, updatable = false)
	private StepEngine engine;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, updatable = false)
	private AgentStepStatus status;

	@Column(name = "write_action", nullable = false, updatable = false)
	private boolean writeAction;

	@Column(name = "started_at", nullable = false, updatable = false)
	private Instant startedAt;

	@Column(name = "duration_ms", nullable = false, updatable = false)
	private long durationMs;

	@Column(name = "inputs_json", nullable = false, updatable = false)
	private String inputsJson;

	@Column(name = "output_json", nullable = false, updatable = false)
	private String outputJson;

	@Column(name = "output_text", updatable = false)
	private String outputText;

	@Column(name = "evidence_json", nullable = false, updatable = false)
	private String evidenceJson;

	@Column(name = "warnings_json", nullable = false, updatable = false)
	private String warningsJson;

	@Column(name = "ai_json", updatable = false)
	private String aiJson;

	@Column(name = "input_tokens", updatable = false)
	private Integer inputTokens;

	@Column(name = "output_tokens", updatable = false)
	private Integer outputTokens;

	@Column(name = "tokens_estimated", nullable = false, updatable = false)
	private boolean tokensEstimated;

	@Column(name = "prev_hash", nullable = false, updatable = false)
	private String prevHash;

	@Column(name = "record_hash", nullable = false, updatable = false)
	private String recordHash;

	protected AgentStep() {
	}

	/** Everything a step records; the hashes are added when it is stored. */
	public record Content(UUID runId, int ordinal, SpecialistRole role, String toolId, StepEngine engine,
			AgentStepStatus status, boolean writeAction, Instant startedAt, long durationMs, String inputsJson,
			String outputJson, String outputText, String evidenceJson, String warningsJson, String aiJson,
			Integer inputTokens, Integer outputTokens, boolean tokensEstimated) {
	}

	public AgentStep(Content c, String prevHash, String recordHash) {
		this.runId = c.runId();
		this.ordinal = c.ordinal();
		this.role = c.role();
		this.toolId = c.toolId();
		this.engine = c.engine();
		this.status = c.status();
		this.writeAction = c.writeAction();
		this.startedAt = c.startedAt();
		this.durationMs = c.durationMs();
		this.inputsJson = c.inputsJson();
		this.outputJson = c.outputJson();
		this.outputText = c.outputText();
		this.evidenceJson = c.evidenceJson();
		this.warningsJson = c.warningsJson();
		this.aiJson = c.aiJson();
		this.inputTokens = c.inputTokens();
		this.outputTokens = c.outputTokens();
		this.tokensEstimated = c.tokensEstimated();
		this.prevHash = prevHash;
		this.recordHash = recordHash;
	}

	/** The stored content again, for re-hashing. */
	public Content content() {
		return new Content(runId, ordinal, role, toolId, engine, status, writeAction, startedAt, durationMs, inputsJson,
				outputJson, outputText, evidenceJson, warningsJson, aiJson, inputTokens, outputTokens, tokensEstimated);
	}

	public UUID getId() {
		return id;
	}

	public UUID getRunId() {
		return runId;
	}

	public int getOrdinal() {
		return ordinal;
	}

	public SpecialistRole getRole() {
		return role;
	}

	public String getToolId() {
		return toolId;
	}

	public StepEngine getEngine() {
		return engine;
	}

	public AgentStepStatus getStatus() {
		return status;
	}

	public boolean isWriteAction() {
		return writeAction;
	}

	public Instant getStartedAt() {
		return startedAt;
	}

	public long getDurationMs() {
		return durationMs;
	}

	public String getInputsJson() {
		return inputsJson;
	}

	public String getOutputJson() {
		return outputJson;
	}

	public String getOutputText() {
		return outputText;
	}

	public String getEvidenceJson() {
		return evidenceJson;
	}

	public String getWarningsJson() {
		return warningsJson;
	}

	public String getAiJson() {
		return aiJson;
	}

	public Integer getInputTokens() {
		return inputTokens;
	}

	public Integer getOutputTokens() {
		return outputTokens;
	}

	public boolean isTokensEstimated() {
		return tokensEstimated;
	}

	public String getPrevHash() {
		return prevHash;
	}

	public String getRecordHash() {
		return recordHash;
	}

}
