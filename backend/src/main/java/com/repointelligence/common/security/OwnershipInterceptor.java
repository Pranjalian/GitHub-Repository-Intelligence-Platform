package com.repointelligence.common.security;

import com.repointelligence.common.user.CurrentUser;
import com.repointelligence.common.exception.ResourceNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * One place that keeps users apart. Every {@code /api} route that names a repository, snapshot, analysis run or
 * investigation in its path is checked here, before the controller runs: when the signed-in user is not the owner
 * the answer is 404, the same as for an id that does not exist, so nobody can probe for other people's ids.
 * Does nothing when no user is signed in (login off: open, single-user mode).
 */
public class OwnershipInterceptor implements HandlerInterceptor {

	private final CurrentUser currentUser;

	private final JdbcTemplate jdbc;

	public OwnershipInterceptor(CurrentUser currentUser, JdbcTemplate jdbc) {
		this.currentUser = currentUser;
		this.jdbc = jdbc;
	}

	@Override
	@SuppressWarnings("unchecked")
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
		UUID userId = currentUser.id().orElse(null);
		if (userId == null) {
			return true;
		}
		Map<String, String> vars = (Map<String, String>) request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
		if (vars == null || vars.isEmpty()) {
			return true;
		}
		String path = request.getRequestURI();
		check(userId, vars.get("repositoryId"),
				"select owner_user_id from repository where id = ?");
		check(userId, vars.get("snapshotId"),
				"select r.owner_user_id from repository_snapshot s join repository r on r.id = s.repository_id where s.id = ?");
		check(userId, vars.get("runId"),
				"select r.owner_user_id from analysis_run a join repository_snapshot s on s.id = a.snapshot_id "
						+ "join repository r on r.id = s.repository_id where a.id = ?");
		if (path.startsWith("/api/v1/investigations/")) {
			check(userId, vars.get("id"),
					"select r.owner_user_id from agent_run g join repository r on r.id = g.repository_id where g.id = ?");
		}
		return true;
	}

	/** An id that is absent from the path is not checked; one that is malformed, unknown or foreign is a 404. */
	private void check(UUID userId, String rawId, String ownerSql) {
		if (rawId == null) {
			return;
		}
		UUID id;
		try {
			id = UUID.fromString(rawId);
		}
		catch (IllegalArgumentException ex) {
			return; // the controller rejects a malformed id with its usual 400
		}
		List<UUID> owners = jdbc.query(ownerSql, (rs, i) -> rs.getObject(1, UUID.class), id);
		if (owners.isEmpty() || !userId.equals(owners.get(0))) {
			throw new ResourceNotFoundException("Not found.");
		}
	}

}
