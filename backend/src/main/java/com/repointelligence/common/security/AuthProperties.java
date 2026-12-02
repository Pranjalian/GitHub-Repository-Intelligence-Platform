package com.repointelligence.common.security;

import jakarta.validation.constraints.Min;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code auth.*}: the bootstrap admin account and the login rules (MVP 8). With {@code enabled=false}
 * (the default) the application is open and none of the other values is used; with {@code enabled=true}
 * the backend rejects every {@code /api/**} call that has no valid session, and refuses to start unless the
 * account is configured (see {@link AuthStartupValidator}).
 *
 * <p>
 * {@code passwordHash} is a secret-adjacent value: {@link #toString()} never prints it.
 *
 * @param enabled turns the login on
 * @param username the one account name ({@code AUTH_USERNAME})
 * @param passwordHash BCrypt hash of the password ({@code AUTH_PASSWORD_HASH}); the password itself is never
 * configured anywhere
 * @param session session lifetimes
 * @param throttle failed-login throttling
 */
@ConfigurationProperties("auth")
public record AuthProperties(@DefaultValue("false") boolean enabled, @DefaultValue("") String username,
		@DefaultValue("") String passwordHash, @DefaultValue Session session, @DefaultValue Throttle throttle,
		@DefaultValue Registration registration, @DefaultValue Limits limits) {

	/**
	 * Sign-up. Closed unless an invite code is set, so strangers cannot spend the GitHub token and AI quota.
	 *
	 * @param inviteCode the code a new user must present ({@code REGISTRATION_INVITE_CODE}); blank = sign-up closed
	 * @param minPasswordLength shortest accepted password
	 */
	public record Registration(@DefaultValue("") String inviteCode, @Min(8) @DefaultValue("10") int minPasswordLength) {

		public boolean open() {
			return !inviteCode.isBlank();
		}

		@Override
		public String toString() {
			return "Registration[inviteCode=" + (inviteCode.isBlank() ? "<unset>" : "<set>") + ", minPasswordLength="
					+ minPasswordLength + "]";
		}

	}

	/**
	 * Per-user usage limits (they protect the shared GitHub token, AI quota and server resources).
	 *
	 * @param maxActiveRunsPerUser queued or running analyses one user may have at a time
	 * @param maxRunsPerUserPerDay new analysis runs one user may start in 24 hours
	 */
	public record Limits(@Min(1) @DefaultValue("2") int maxActiveRunsPerUser,
			@Min(1) @DefaultValue("30") int maxRunsPerUserPerDay) {
	}

	/**
	 * @param idleTimeout the session ends after this long without a request
	 * @param absoluteTimeout the session ends this long after login, however active it is
	 */
	public record Session(@DefaultValue("PT2H") Duration idleTimeout, @DefaultValue("PT12H") Duration absoluteTimeout) {
	}

	/**
	 * @param maxFailures failures per key (client address, username) that cause a lockout
	 * @param window the lockout lasts this long; failures older than this are forgotten
	 * @param maxTrackedKeys cap on remembered keys, so unknown usernames cannot grow memory without bound
	 */
	public record Throttle(@Min(1) @DefaultValue("5") int maxFailures, @DefaultValue("PT15M") Duration window,
			@Min(100) @DefaultValue("10000") int maxTrackedKeys) {
	}

	@Override
	public String toString() {
		return "AuthProperties[enabled=" + enabled + ", username=" + (username.isBlank() ? "<unset>" : "<set>")
				+ ", passwordHash=" + (passwordHash.isBlank() ? "<unset>" : "<set>") + ", session=" + session
				+ ", throttle=" + throttle + ", registration=" + registration
				+ ", limits=" + limits + "]";
	}

}
