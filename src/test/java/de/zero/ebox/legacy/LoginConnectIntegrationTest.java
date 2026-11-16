package de.zero.ebox.legacy;

import static de.zero.ebox.db.legacy.Tables.SESSIONS;
import static de.zero.ebox.db.legacy.Tables.USERS;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;

import de.zero.ebox.FakeKeycloak;
import de.zero.ebox.SeededLegacyDatabaseTestConfiguration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code user/login} und {@code connect} (E5/03, E5/04) gegen einen Fake-Keycloak, Umgebung „test“ mit
 * Anonym-Sperre: der Login muss trotzdem anonym gehen.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
		"ebox.drupal.base-url=https://test.dj-junkies.de", "ebox.legacy.anonym-lesen=false" })
@Import(SeededLegacyDatabaseTestConfiguration.class)
class LoginConnectIntegrationTest {

	private static final String COOKIE = "SESSd00cf1920ea07e2845b40935ee58e292";

	static final FakeKeycloak KEYCLOAK = new FakeKeycloak();

	@DynamicPropertySource
	static void keycloak(DynamicPropertyRegistry registry) {
		registry.add("ebox.keycloak.issuer", KEYCLOAK::issuer);
		registry.add("ebox.keycloak.login-client-secret", () -> FakeKeycloak.SECRET);
	}

	@Autowired
	DSLContext dsl;

	@LocalServerPort
	int port;

	RestClient client;

	final JsonMapper mapper = JsonMapper.builder().build();

	@BeforeEach
	void setUp() {
		client = RestClient.builder().baseUrl("http://localhost:" + port)
				.defaultStatusHandler(status -> true, (request, response) -> {
				})
				.build();
		KEYCLOAK.konto("nutzer", "richtiges-passwort", 2, "nutzer");
		KEYCLOAK.konto("ohneuid", "richtiges-passwort", null, "nutzer");
		KEYCLOAK.verfuegbar(true);
		KEYCLOAK.serviceAccount(true);
	}

	@AfterEach
	void aufraeumen() {
		dsl.deleteFrom(SESSIONS).execute();
		dsl.update(USERS).set(USERS.LOGIN, 1793473200).set(USERS.ACCESS, 1793473200).where(USERS.UID.eq(2)).execute();
		dsl.update(USERS).set(USERS.STATUS, (short) 1).where(USERS.UID.eq(2)).execute();
		dsl.update(USERS).set(USERS.STATUS, (short) 1).set(USERS.PASS, "43055c4e40c6f7f75f9bc9742bdca864")
				.where(USERS.UID.eq(3)).execute();
	}

	/** md5("altes-passwort") wie Drupal 6 es in users.pass ablegt. */
	private void drupalPasswort() {
		dsl.update(USERS).set(USERS.PASS, "c0489e44683b50e8092708a54ce84b64").where(USERS.UID.eq(3)).execute();
	}

	@Test
	void drupalPasswortWirdBeimLoginUebernommen() {
		drupalPasswort();
		FakeKeycloak.Konto konto = KEYCLOAK.kontoOhnePasswort("uploader", 3, "nutzer", "uploader");
		assertThat(login("username=uploader&password=falsch").getStatusCode().value()).isEqualTo(401);
		assertThat(konto.hatPasswort()).isFalse();

		ResponseEntity<String> antwort = login("username=Uploader&password=altes-passwort");
		assertThat(antwort.getStatusCode().value()).isEqualTo(200);
		assertThat(json(antwort).path("user").path("uid").asString()).isEqualTo("3");
		assertThat(konto.hatPasswort()).isTrue();
		// danach prüft Keycloak selbst (übernommener Hash)
		dsl.update(USERS).set(USERS.PASS, "").where(USERS.UID.eq(3)).execute();
		assertThat(login("username=uploader&password=altes-passwort").getStatusCode().value()).isEqualTo(200);
		assertThat(login("username=uploader&password=falsch").getStatusCode().value()).isEqualTo(401);
	}

	@Test
	void keineUebernahmeWennKeycloakSchonEinPasswortHat() {
		drupalPasswort();
		KEYCLOAK.konto("uploader", "neues-passwort", 3, "nutzer", "uploader");
		assertThat(login("username=uploader&password=altes-passwort").getStatusCode().value()).isEqualTo(401);
		assertThat(login("username=uploader&password=neues-passwort").getStatusCode().value()).isEqualTo(200);
	}

	@Test
	void keineUebernahmeFuerGesperrteKonten() {
		drupalPasswort();
		FakeKeycloak.Konto konto = KEYCLOAK.kontoOhnePasswort("uploader", 3, "nutzer", "uploader");
		konto.gesperrt(true);
		assertThat(login("username=uploader&password=altes-passwort").getStatusCode().value()).isEqualTo(401);
		konto.gesperrt(false);
		dsl.update(USERS).set(USERS.STATUS, (short) 0).where(USERS.UID.eq(3)).execute();
		assertThat(login("username=uploader&password=altes-passwort").getStatusCode().value()).isEqualTo(401);
		assertThat(konto.hatPasswort()).isFalse();
		assertThat(dsl.fetchCount(SESSIONS)).isZero();
	}

	@Test
	void uebernahmeOhneAdminRechte503() {
		drupalPasswort();
		KEYCLOAK.kontoOhnePasswort("uploader", 3, "nutzer", "uploader");
		KEYCLOAK.serviceAccount(false);
		assertThat(login("username=uploader&password=altes-passwort").getStatusCode().value()).isEqualTo(503);
	}

	@Test
	void loginWieDrupalMitSessionUndCookie() {
		ResponseEntity<String> antwort = login("username=Nutzer&password=richtiges-passwort");
		assertThat(antwort.getStatusCode().value()).isEqualTo(200);
		JsonNode json = json(antwort);
		String sid = json.path("sessid").asString();
		assertThat(sid).matches("[0-9a-f]{32}");
		assertThat(json.path("session_name").asString()).isEqualTo(COOKIE);
		JsonNode user = json.path("user");
		assertThat(user.path("uid").asString()).isEqualTo("2");
		assertThat(user.path("uid").isString()).isTrue();
		assertThat(user.path("name").asString()).isEqualTo("nutzer");
		assertThat(user.path("token").asString()).isEqualTo("devtokennutzer");
		assertThat(mapper.convertValue(user.path("roles"), Map.class))
				.containsExactly(Map.entry("2", "authenticated user"), Map.entry("9", "mischungxl"));
		assertThat(user.has("pass")).isFalse();
		assertThat(user.has("mail")).isFalse();
		assertThat(user.has("init")).isFalse();
		assertThat(user.has("data")).isFalse();

		String cookie = antwort.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
		assertThat(cookie).startsWith(COOKIE + "=" + sid + ";").contains("Path=/", "Domain=test.dj-junkies.de",
				"Max-Age=2600000", "Secure", "HttpOnly");

		// Drupal (und ebox-backend) erkennen die Session
		assertThat(dsl.fetchCount(SESSIONS, SESSIONS.SID.eq(sid).and(SESSIONS.UID.eq(2)))).isEqualTo(1);
		assertThat(dsl.select(USERS.LOGIN).from(USERS).where(USERS.UID.eq(2)).fetchOne(USERS.LOGIN)).isGreaterThan(1793473200);
		JsonNode connect = json(client.post().uri("/js-api/mischungxl/connect").header(HttpHeaders.COOKIE, COOKIE + "=" + sid)
				.retrieve().toEntity(String.class));
		assertThat(connect.path("sessid").asString()).isEqualTo(sid);
		assertThat(connect.path("user").path("uid").asString()).isEqualTo("2");
	}

	@Test
	void loginAlsJson() {
		ResponseEntity<String> antwort = client.post().uri("/js-api/user/login.json").contentType(MediaType.APPLICATION_JSON)
				.body("{\"username\":\"nutzer\",\"password\":\"richtiges-passwort\"}").retrieve().toEntity(String.class);
		assertThat(antwort.getStatusCode().value()).isEqualTo(200);
		assertThat(json(antwort).path("user").path("name").asString()).isEqualTo("nutzer");
	}

	@Test
	void falscheZugangsdaten401MitNull() {
		for (String body : List.of("username=nutzer&password=falsch", "username=unbekannt&password=x",
				"username=ohneuid&password=richtiges-passwort", "username=nutzer&password=")) {
			ResponseEntity<String> antwort = login(body);
			assertThat(antwort.getStatusCode().value()).as(body).isEqualTo(401);
			assertThat(antwort.getBody()).as(body).isEqualTo("[null]");
		}
		dsl.update(USERS).set(USERS.STATUS, (short) 0).where(USERS.UID.eq(2)).execute();
		assertThat(login("username=nutzer&password=richtiges-passwort").getStatusCode().value()).isEqualTo(401);
		assertThat(dsl.fetchCount(SESSIONS)).isZero();
	}

	@Test
	void fehlendesArgument401Leer() {
		ResponseEntity<String> antwort = login("username=nutzer");
		assertThat(antwort.getStatusCode().value()).isEqualTo(401);
		assertThat(antwort.getBody()).isNull();
	}

	@Test
	void schonAngemeldet406() {
		assertThat(client.post().uri("/js-api/user/login?token=devtokennutzer").contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.body("username=nutzer&password=richtiges-passwort").retrieve().toEntity(String.class).getStatusCode().value())
				.isEqualTo(406);
		// ungültiger Token: tokenauth bricht vorher mit 403 ab
		assertThat(client.post().uri("/js-api/user/login?token=gibtsnicht").contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.body("username=nutzer&password=richtiges-passwort").retrieve().toEntity(String.class).getStatusCode().value())
				.isEqualTo(403);
	}

	@Test
	void keycloakWeg503() {
		KEYCLOAK.verfuegbar(false);
		assertThat(login("username=nutzer&password=richtiges-passwort").getStatusCode().value()).isEqualTo(503);
	}

	@Test
	void connectMitTokenUndJwt() {
		JsonNode mitToken = json(client.post().uri("/js-api/mischungxl/connect.json?token=devtokenmadmin").retrieve()
				.toEntity(String.class));
		assertThat(mitToken.path("sessid").asString()).isEmpty();
		assertThat(mitToken.path("user").path("uid").asString()).isEqualTo("4");
		assertThat(mitToken.path("user").path("token").asString()).isEqualTo("devtokenmadmin");
		assertThat(mitToken.path("user").has("pass")).isFalse();

		ResponseEntity<String> mitJwt = client.post().uri("/js-api/mischungxl/connect")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + KEYCLOAK.token(3, "nutzer", "uploader")).retrieve().toEntity(String.class);
		assertThat(mitJwt.getStatusCode().value()).isEqualTo(200);
		assertThat(json(mitJwt).path("user").path("name").asString()).isEqualTo("uploader");
		assertThat(json(mitJwt).path("user").path("token").asString()).isEqualTo("devtokenuploader");
	}

	@Test
	void ungueltigesJwt401() {
		String fremderIssuer = KEYCLOAK.token("http://anderer/realms/test", "ebox-frontend", 2, Instant.now().plusSeconds(60), "nutzer");
		String abgelaufen = KEYCLOAK.token(KEYCLOAK.issuer(), "ebox-frontend", 2, Instant.now().minusSeconds(600), "nutzer");
		String fremderClient = KEYCLOAK.token(KEYCLOAK.issuer(), "account-console", 2, Instant.now().plusSeconds(60), "nutzer");
		String ohneUid = KEYCLOAK.token(null, "nutzer");
		for (String jwt : List.of(fremderIssuer, abgelaufen, fremderClient, ohneUid, "kein.jwt.da")) {
			ResponseEntity<String> antwort = client.post().uri("/js-api/mischungxl/connect?token=devtokennutzer")
					.header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt).retrieve().toEntity(String.class);
			assertThat(antwort.getStatusCode().value()).isEqualTo(401);
			assertThat(antwort.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).startsWith("Bearer");
		}
		dsl.update(USERS).set(USERS.STATUS, (short) 0).where(USERS.UID.eq(2)).execute();
		assertThat(client.post().uri("/js-api/mischungxl/connect").header(HttpHeaders.AUTHORIZATION, "Bearer " + KEYCLOAK.token(2, "nutzer"))
				.retrieve().toEntity(String.class).getStatusCode().value()).isEqualTo(401);
	}

	@Test
	void connectAnonymBeiAnonymSperreVerboten() {
		assertThat(client.post().uri("/js-api/mischungxl/connect").retrieve().toEntity(String.class).getStatusCode().value())
				.isEqualTo(403);
	}

	private ResponseEntity<String> login(String body) {
		return client.post().uri("/js-api/user/login").contentType(MediaType.APPLICATION_FORM_URLENCODED).body(body).retrieve()
				.toEntity(String.class);
	}

	private JsonNode json(ResponseEntity<String> antwort) {
		return mapper.readTree(antwort.getBody());
	}
}
