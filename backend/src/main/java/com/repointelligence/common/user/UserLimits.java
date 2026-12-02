package com.repointelligence.common.user;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code auth.limits.*}: per-user usage limits, so one account cannot use up the shared GitHub token, AI quota and
 * server.
 *
 * @param maxActiveRunsPerUser queued or running analyses one user may have at a time
 * @param maxRunsPerUserPerDay new analysis runs one user may start in 24 hours
 */
@ConfigurationProperties("auth.limits")
public record UserLimits(@Min(1) @DefaultValue("2") int maxActiveRunsPerUser,
		@Min(1) @DefaultValue("30") int maxRunsPerUserPerDay) {
}
