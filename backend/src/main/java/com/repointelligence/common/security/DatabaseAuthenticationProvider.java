package com.repointelligence.common.security;

import com.repointelligence.common.user.AppUserPrincipal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * Checks a username and password against the {@code app_user} table.
 *
 * <p>
 * Timing: a BCrypt comparison runs on every attempt, against a dummy hash of the same cost when the username is
 * unknown, so response time does not reveal which usernames exist. Every failure is the same exception and message.
 */
public class DatabaseAuthenticationProvider implements AuthenticationProvider {

	/** BCrypt only reads the first 72 bytes; anything longer cannot be anyone's password. */
	static final int BCRYPT_MAX_PASSWORD_BYTES = 72;

	public static final String ROLE_USER = "ROLE_USER";

	public static final String ROLE_ADMIN = "ROLE_ADMIN";

	/** Cost 12, like the hashes this application creates. */
	static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder(12);

	private final AppUserRepository users;

	private final String dummyHash = ENCODER.encode("not-a-real-password");

	public DatabaseAuthenticationProvider(AppUserRepository users) {
		this.users = users;
	}

	@Override
	public Authentication authenticate(Authentication authentication) {
		String username = authentication.getPrincipal() == null ? "" : authentication.getPrincipal().toString().strip();
		String password = authentication.getCredentials() == null ? "" : authentication.getCredentials().toString();

		AppUser user = username.isEmpty() || username.length() > 256 ? null
				: users.findByUsernameIgnoreCase(username).orElse(null);
		boolean passwordFits = password.getBytes(StandardCharsets.UTF_8).length <= BCRYPT_MAX_PASSWORD_BYTES;
		// Always one BCrypt comparison, whatever else is wrong.
		boolean passwordMatches = ENCODER.matches(passwordFits ? password : "",
				user != null ? user.getPasswordHash() : dummyHash);

		if (user == null || !passwordFits || !passwordMatches) {
			throw new BadCredentialsException("Invalid username or password");
		}
		List<SimpleGrantedAuthority> roles = user.isAdmin()
				? List.of(new SimpleGrantedAuthority(ROLE_USER), new SimpleGrantedAuthority(ROLE_ADMIN))
				: List.of(new SimpleGrantedAuthority(ROLE_USER));
		return UsernamePasswordAuthenticationToken.authenticated(new AppUserPrincipal(user.getId(), user.getUsername()),
				null, roles);
	}

	@Override
	public boolean supports(Class<?> authentication) {
		return UsernamePasswordAuthenticationToken.class.isAssignableFrom(authentication);
	}

}
