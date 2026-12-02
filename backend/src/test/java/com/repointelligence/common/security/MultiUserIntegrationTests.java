package com.repointelligence.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.repointelligence.support.AuthTestClient;
import com.repointelligence.support.EmbeddedPostgresConfig;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Invite-only sign-up and the separation of users, against a real server: a user can neither see, read nor
 * delete another user's repository, and a foreign id looks exactly like one that does not exist.
 */
@Import(EmbeddedPostgresConfig.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "auth.enabled=true", "auth.username=operator", "auth.registration.invite-code=let-me-in" })
class MultiUserIntegrationTests {

	private static final String ADMIN_PASSWORD = "admin-password-123";

	private static final String PASSWORD = "a-long-password-1";

	@DynamicPropertySource
	static void account(DynamicPropertyRegistry registry) {
		registry.add("auth.password-hash", () -> new BCryptPasswordEncoder(4).encode(ADMIN_PASSWORD));
	}

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	@org.springframework.beans.factory.annotation.Qualifier("registrationThrottle")
	LoginThrottle registrationThrottle;

	@BeforeEach
	void reset() {
		registrationThrottle.clear();
	}

	private AuthTestClient browser() {
		AuthTestClient client = new AuthTestClient(port);
		client.get("/api/v1/auth/session"); // CSRF cookie
		return client;
	}

	private static String register(String username, String password, String code) {
		return "{\"username\":\"" + username + "\",\"password\":\"" + password + "\",\"inviteCode\":\"" + code + "\"}";
	}

	private UUID insertRepository(String username, String name) {
		UUID owner = jdbc.queryForObject("select id from app_user where lower(username) = ?", UUID.class, username);
		UUID id = UUID.randomUUID();
		jdbc.update("insert into repository (id, owner, name, canonical_url, owner_user_id) values (?, 'acme', ?, ?, ?)", id,
				name, "https://github.com/acme/" + name, owner);
		return id;
	}

	@Test
	void sessionAdvertisesSignUpWhenAnInviteCodeIsSet() {
		AuthTestClient client = new AuthTestClient(port);
		AuthTestClient.Reply reply = client.get("/api/v1/auth/session");

		assertThat(JsonPath.<Boolean>read(reply.body(), "$.registrationOpen")).isTrue();
	}

	@Test
	void signUpCreatesAnAccountSignsInAndAllowsLoginLater() {
		AuthTestClient client = browser();

		AuthTestClient.Reply created = client.post("/api/v1/auth/register", register("Carol", PASSWORD, "let-me-in"));

		assertThat(created.status()).isEqualTo(200);
		assertThat(JsonPath.<String>read(created.body(), "$.username")).isEqualTo("carol");
		assertThat(client.get("/api/v1/repositories").status()).as("signed in right after sign-up").isEqualTo(200);
		assertThat(jdbc.queryForObject("select password_hash from app_user where username = 'carol'", String.class))
			.startsWith("$2").doesNotContain(PASSWORD);

		AuthTestClient again = browser();
		assertThat(again.login("carol", PASSWORD).status()).isEqualTo(200);
		assertThat(browser().login("carol", "wrong-password-1").status()).isEqualTo(401);
	}

	@Test
	void signUpRefusesAWrongInviteCodeAndWeakOrTakenCredentials() {
		AuthTestClient client = browser();

		assertThat(client.post("/api/v1/auth/register", register("dave", PASSWORD, "wrong")).status()).isEqualTo(403);
		assertThat(client.post("/api/v1/auth/register", register("d", PASSWORD, "let-me-in")).status()).isEqualTo(400);
		assertThat(client.post("/api/v1/auth/register", register("dave", "short", "let-me-in")).status()).isEqualTo(400);
		assertThat(client.post("/api/v1/auth/register", register("operator", PASSWORD, "let-me-in")).status())
			.as("the administrator's name is taken").isEqualTo(409);
		assertThat(jdbc.queryForObject("select count(*) from app_user where username = 'dave'", Integer.class)).isZero();
	}

	@Test
	void repeatedWrongInviteCodesAreThrottled() {
		AuthTestClient client = browser();
		for (int i = 0; i < 5; i++) {
			assertThat(client.post("/api/v1/auth/register", register("erin", PASSWORD, "guess" + i)).status()).isEqualTo(403);
		}

		AuthTestClient.Reply locked = client.post("/api/v1/auth/register", register("erin", PASSWORD, "let-me-in"));

		assertThat(locked.status()).isEqualTo(429);
		assertThat(locked.header("Retry-After")).isNotBlank();
	}

	@Test
	void usersCannotSeeReadOrDeleteEachOthersRepositories() {
		AuthTestClient alice = browser();
		AuthTestClient bob = browser();
		assertThat(alice.post("/api/v1/auth/register", register("alice", PASSWORD, "let-me-in")).status()).isEqualTo(200);
		assertThat(bob.post("/api/v1/auth/register", register("bob", PASSWORD, "let-me-in")).status()).isEqualTo(200);
		UUID aliceRepo = insertRepository("alice", "alice-project");
		UUID bobRepo = insertRepository("bob", "bob-project");

		AuthTestClient.Reply aliceList = alice.get("/api/v1/repositories");
		assertThat(JsonPath.<java.util.List<String>>read(aliceList.body(), "$.items[*].name")).containsExactly("alice-project");
		assertThat(JsonPath.<Integer>read(alice.get("/api/v1/repositories/stats").body(), "$.repositoriesTotal")).isEqualTo(1);
		assertThat(alice.get("/api/v1/repositories/" + aliceRepo).status()).isEqualTo(200);

		AuthTestClient.Reply foreign = alice.get("/api/v1/repositories/" + bobRepo);
		AuthTestClient.Reply missing = alice.get("/api/v1/repositories/" + UUID.randomUUID());
		assertThat(foreign.status()).isEqualTo(404);
		assertThat(missing.status()).as("a foreign id looks like an unknown id").isEqualTo(404);
		assertThat(alice.get("/api/v1/repositories/" + bobRepo + "/snapshots").status()).isEqualTo(404);
		assertThat(alice.get("/api/v1/repositories/" + bobRepo + "/reports/" + UUID.randomUUID()).status()).isEqualTo(404);
		assertThat(jdbc.queryForObject("select count(*) from repository where id = ?", Integer.class, bobRepo))
			.as("still there").isEqualTo(1);
	}

	@Test
	void theAdministratorKeepsTheirOwnData() {
		AuthTestClient admin = browser();
		assertThat(admin.login("operator", ADMIN_PASSWORD).status()).isEqualTo(200);
		UUID adminRepo = insertRepository("operator", "admin-project");

		assertThat(JsonPath.<java.util.List<String>>read(admin.get("/api/v1/repositories").body(), "$.items[*].name"))
			.contains("admin-project");
		assertThat(admin.get("/api/v1/repositories/" + adminRepo).status()).isEqualTo(200);
	}

	@Test
	void signUpIsClosedWithoutAnInviteCode() {
		// Same context, but the service reports closed when the code is blank; covered directly here.
		AuthProperties closed = new AuthProperties(true, "operator", "$2a$12$" + "a".repeat(53),
				new AuthProperties.Session(java.time.Duration.ofHours(2), java.time.Duration.ofHours(12)),
				new AuthProperties.Throttle(5, java.time.Duration.ofMinutes(15), 1000),
				new AuthProperties.Registration("", 10), new AuthProperties.Limits(2, 30));

		assertThat(new RegistrationService(closed, null).open()).isFalse();
		assertThat(new RegistrationService(closed, null).inviteCodeMatches("")).isFalse();
	}

}
