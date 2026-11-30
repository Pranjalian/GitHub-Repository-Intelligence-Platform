package com.repointelligence.agent.infrastructure;

import com.repointelligence.agent.domain.AgentStep;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AgentStepRepository extends JpaRepository<AgentStep, UUID> {

	List<AgentStep> findByRunIdOrderByOrdinalAsc(UUID runId);

	long countByRunId(UUID runId);

}
