package com.repointelligence.repository.infrastructure.persistence;

import com.repointelligence.repository.domain.TrackedRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TrackedRepositoryRepository extends JpaRepository<TrackedRepository, UUID> {

	/**
	 * GitHub owner and repository names are case-insensitive (matches the unique indexes on lower()). One user's
	 * copy of a repository is separate from every other user's.
	 */
	Optional<TrackedRepository> findByHostAndOwnerIgnoreCaseAndNameIgnoreCaseAndOwnerUserId(String host, String owner,
			String name, UUID ownerUserId);

	/** Open mode (login off): the shared, ownerless copy. */
	Optional<TrackedRepository> findByHostAndOwnerIgnoreCaseAndNameIgnoreCaseAndOwnerUserIdIsNull(String host,
			String owner, String name);

	Page<TrackedRepository> findByOwnerUserId(UUID ownerUserId, Pageable pageable);

	Page<TrackedRepository> findByOwnerUserIdIsNull(Pageable pageable);

	long countByOwnerUserId(UUID ownerUserId);

	long countByOwnerUserIdIsNull();

}
