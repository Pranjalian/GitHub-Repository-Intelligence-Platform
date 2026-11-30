package com.repointelligence.agent.infrastructure;

import com.repointelligence.agent.domain.AgentRun;
import com.repointelligence.agent.domain.AgentRunStatus;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AgentRunRepository extends JpaRepository<AgentRun, UUID> {

	/** History of one commit of one repository, newest first. */
	List<AgentRun> findByRepositoryIdAndSnapshotIdOrderByRequestedAtDesc(UUID repositoryId, UUID snapshotId);

	boolean existsBySnapshotIdAndStatusIn(UUID snapshotId, Collection<AgentRunStatus> statuses);

	List<AgentRun> findByStatusIn(Collection<AgentRunStatus> statuses);

	long countByStatusIn(Collection<AgentRunStatus> statuses);

}
