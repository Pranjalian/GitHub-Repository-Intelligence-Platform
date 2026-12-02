package com.repointelligence.common.security;

import java.util.Optional;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * The signed-in user of the current request. Empty when there is none, which is the case with
 * {@code auth.enabled=false} (open, single-user mode: everything is shared). With the login on, the only
 * authentication this application creates carries an {@link AppUserPrincipal}.
 */
@Component
public class CurrentUser {

	public Optional<UUID> id() {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication != null && authentication.isAuthenticated()
				&& authentication.getPrincipal() instanceof AppUserPrincipal principal) {
			return Optional.of(principal.id());
		}
		return Optional.empty();
	}

}
