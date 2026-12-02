package com.repointelligence.common.security;

import java.security.Principal;
import java.util.UUID;

/** The signed-in user, as stored in the session. Holds no secret. */
public record AppUserPrincipal(UUID id, String username) implements Principal {

	@Override
	public String getName() {
		return username;
	}

}
