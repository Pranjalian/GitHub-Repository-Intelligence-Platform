package com.repointelligence.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.repointelligence.common.user.AppUserPrincipal;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

class DatabaseAuthenticationProviderTests {

	private static final String PASSWORD = "correct-horse-battery-staple";

	private final AppUserRepository users = mock(AppUserRepository.class);

	private final DatabaseAuthenticationProvider provider = new DatabaseAuthenticationProvider(users);

	private final AppUser alice = new AppUser("alice", DatabaseAuthenticationProvider.ENCODER.encode(PASSWORD), false);

	private final AppUser admin = new AppUser("operator", DatabaseAuthenticationProvider.ENCODER.encode(PASSWORD), true);

	DatabaseAuthenticationProviderTests() {
		when(users.findByUsernameIgnoreCase("alice")).thenReturn(Optional.of(alice));
		when(users.findByUsernameIgnoreCase("ALICE")).thenReturn(Optional.of(alice));
		when(users.findByUsernameIgnoreCase("operator")).thenReturn(Optional.of(admin));
		when(users.findByUsernameIgnoreCase("nobody")).thenReturn(Optional.empty());
	}

	@Test
	void acceptsAKnownUserCaseInsensitivelyAndGrantsTheUserRole() {
		Authentication result = provider.authenticate(token("ALICE", PASSWORD));

		assertThat(result.isAuthenticated()).isTrue();
		assertThat(result.getName()).isEqualTo("alice");
		assertThat(result.getPrincipal()).isInstanceOf(AppUserPrincipal.class);
		assertThat(result.getAuthorities()).extracting(Object::toString).containsExactly("ROLE_USER");
		assertThat(result.getCredentials()).as("the password is not kept").isNull();
	}

	@Test
	void theAdministratorAlsoGetsTheAdminRole() {
		Authentication result = provider.authenticate(token("operator", PASSWORD));

		assertThat(result.getAuthorities()).extracting(Object::toString).containsExactly("ROLE_USER", "ROLE_ADMIN");
	}

	@Test
	void everyKindOfFailureLooksTheSame() {
		for (String[] attempt : new String[][] { { "alice", "wrong" }, { "nobody", PASSWORD }, { "nobody", "wrong" }, { "", "" },
				{ "alice", "x".repeat(500) }, { "alice", PASSWORD + "x" }, { "x".repeat(300), PASSWORD } }) {
			assertThatThrownBy(() -> provider.authenticate(token(attempt[0], attempt[1])))
				.isInstanceOf(BadCredentialsException.class)
				.hasMessage("Invalid username or password");
		}
	}

	private static Authentication token(String username, String password) {
		return UsernamePasswordAuthenticationToken.unauthenticated(username, password);
	}

}
