package com.repointelligence.common.security;

import com.repointelligence.common.user.AppUserPrincipal;
import com.repointelligence.common.exception.BadRequestException;
import com.repointelligence.common.exception.ConflictException;
import com.repointelligence.common.exception.ResourceNotFoundException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

/** Creates accounts for people who hold the invite code. */
@Service
public class RegistrationService {

	/** Lower-case letters, digits, dot, underscore and hyphen; 3 to 32 characters, starting with a letter or digit. */
	static final Pattern USERNAME = Pattern.compile("^[a-z0-9][a-z0-9._-]{2,31}$");

	private final AuthProperties properties;

	private final AppUserRepository users;

	public RegistrationService(AuthProperties properties, AppUserRepository users) {
		this.properties = properties;
		this.users = users;
	}

	public boolean open() {
		return properties.enabled() && properties.registration().open();
	}

	/** Whether the presented code is the invite code (constant-time). */
	public boolean inviteCodeMatches(String presented) {
		if (!open() || presented == null) {
			return false;
		}
		return MessageDigest.isEqual(sha(presented.strip()), sha(properties.registration().inviteCode().strip()));
	}

	/**
	 * Creates the user and returns an authenticated token for the new session.
	 *
	 * @throws ResourceNotFoundException when sign-up is closed
	 * @throws BadRequestException when the username or password is not acceptable
	 */
	public Authentication register(String rawUsername, String password) {
		if (!open()) {
			throw new ResourceNotFoundException("Sign-up is not available on this server.");
		}
		String username = rawUsername == null ? "" : rawUsername.strip().toLowerCase(Locale.ROOT);
		if (!USERNAME.matcher(username).matches()) {
			throw new BadRequestException(
					"Username must be 3 to 32 characters: letters, digits, dot, underscore or hyphen, starting with a letter or digit.");
		}
		int min = properties.registration().minPasswordLength();
		if (password == null || password.length() < min) {
			throw new BadRequestException("Password must be at least " + min + " characters.");
		}
		if (password.getBytes(StandardCharsets.UTF_8).length > DatabaseAuthenticationProvider.BCRYPT_MAX_PASSWORD_BYTES) {
			throw new BadRequestException("Password must be at most 72 bytes long.");
		}
		if (users.existsByUsernameIgnoreCase(username)) {
			throw new ConflictException("That username is already taken.");
		}
		AppUser user;
		try {
			user = users.saveAndFlush(new AppUser(username, DatabaseAuthenticationProvider.ENCODER.encode(password), false));
		}
		catch (DataIntegrityViolationException ex) {
			throw new ConflictException("That username is already taken.");
		}
		return UsernamePasswordAuthenticationToken.authenticated(new AppUserPrincipal(user.getId(), user.getUsername()),
				null, java.util.List.of(new SimpleGrantedAuthority(DatabaseAuthenticationProvider.ROLE_USER)));
	}

	private static byte[] sha(String value) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
		}
		catch (java.security.NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
