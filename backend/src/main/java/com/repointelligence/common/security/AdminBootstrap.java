package com.repointelligence.common.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * With the login on, makes sure the account from {@code AUTH_USERNAME} / {@code AUTH_PASSWORD_HASH} exists as an
 * administrator (its hash follows the variable, so rotating the variable rotates the password) and hands every
 * repository that has no owner (analyzed before sign-up existed, or in open mode) to it.
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

	private final AuthProperties properties;

	private final AppUserRepository users;

	private final JdbcTemplate jdbc;

	private final TransactionTemplate transaction;

	public AdminBootstrap(AuthProperties properties, AppUserRepository users, JdbcTemplate jdbc,
			PlatformTransactionManager txManager) {
		this.properties = properties;
		this.users = users;
		this.jdbc = jdbc;
		this.transaction = new TransactionTemplate(txManager);
	}

	@Override
	public void run(ApplicationArguments args) {
		if (!properties.enabled()) {
			return;
		}
		transaction.executeWithoutResult(status -> {
			String name = properties.username().strip().toLowerCase(java.util.Locale.ROOT);
			AppUser admin = users.findByUsernameIgnoreCase(name).orElseGet(() -> new AppUser(name, properties.passwordHash(), true));
			admin.setPasswordHash(properties.passwordHash());
			admin.setAdmin(true);
			admin = users.saveAndFlush(admin);
			int claimed = jdbc.update("update repository set owner_user_id = ? where owner_user_id is null", admin.getId());
			if (claimed > 0) {
				log.info("Assigned {} existing repositories to the administrator account", claimed);
			}
		});
	}

}
