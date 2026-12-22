package de.zero.ebox.user;

import static de.zero.ebox.db.legacy.Tables.SESSIONS;
import static de.zero.ebox.db.legacy.Tables.TOKENAUTH_TOKENS;
import static de.zero.ebox.db.legacy.Tables.USERS;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import de.zero.ebox.SeededLegacyDatabaseTestConfiguration;

/**
 * Auth-Etappe 1 gegen den Seed-Datensatz, über den internen Diagnose-Endpunkt
 * {@code /ebox/internal/whoami}. Die Umgebung ist „test“; der Cookie-Name wird im Test bewusst
 * ausgeschrieben, um die Ableitung aus {@code ebox.drupal.base-url} mitzuprüfen.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
		"ebox.drupal.base-url=https://test.dj-junkies.de",
		// Für den Log-Test: Ausgaben, die URL samt Query bzw. SQL samt Bind-Werten enthalten
		"logging.level.org.springframework.web.servlet.DispatcherServlet=debug",
		"logging.level.org.jooq.tools.LoggerListener=debug" })
@Import(SeededLegacyDatabaseTestConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class NutzerErkennungIntegrationTest {

	private static final String SESSION_COOKIE = "SESSd00cf1920ea07e2845b40935ee58e292";

	@Autowired
	DSLContext dsl;

	@Autowired
	DrupalSessions sessions;

	@LocalServerPort
	int port;

	RestClient client;

	record Antwort(Integer uid, String name, List<Rolle> rollen, Anmeldeweg anmeldeweg) {
	}

	@BeforeEach
	void setUp() {
		client = RestClient.builder().baseUrl("http://localhost:" + port)
				.defaultStatusHandler(status -> true, (request, response) -> {
				})
				.build();
	}

	@Test
	void tokenJeSeedNutzer() {
		assertNutzer(whoami("devtokenadmin", null), 1, "admin", Anmeldeweg.TOKEN, Rolle.ADMIN, Rolle.NUTZER);
		assertNutzer(whoami("devtokennutzer", null), 2, "nutzer", Anmeldeweg.TOKEN, Rolle.NUTZER);
		// Uploader: in Drupal nur "mischungxl", eine Uploader-Rolle gibt es dort nicht
		assertNutzer(whoami("devtokenuploader", null), 3, "uploader", Anmeldeweg.TOKEN, Rolle.NUTZER);
		assertNutzer(whoami("devtokenmadmin", null), 4, "madmin", Anmeldeweg.TOKEN, Rolle.ADMIN, Rolle.NUTZER);
		assertNutzer(whoami("devtokenrssdl", null), 5, "rssdl", Anmeldeweg.TOKEN, Rolle.ADMIN, Rolle.NUTZER);
	}

	@Test
	void ungueltigerTokenWie403InDrupal() {
		assertThat(get("/ebox/internal/whoami?token=gibtsnicht", null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(get("/ebox/internal/whoami?token=", null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		// Groß-/Kleinschreibung zählt wie in Postgres
		assertThat(get("/ebox/internal/whoami?token=DEVTOKENNUTZER", null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test
	void tokenOhneRechtAccessTokenauthWirdAbgelehnt() {
		// Nutzer ohne Drupal-Rolle: "authenticated user" hat "access tokenauth" nicht
		dsl.insertInto(USERS).set(USERS.UID, 99).set(USERS.NAME, "ohnerolle").set(USERS.STATUS, (short) 1).execute();
		dsl.insertInto(TOKENAUTH_TOKENS).set(TOKENAUTH_TOKENS.UID, 99).set(TOKENAUTH_TOKENS.TOKEN, "devtokenohnerolle").execute();
		try {
			assertThat(get("/ebox/internal/whoami?token=devtokenohnerolle", null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		}
		finally {
			dsl.deleteFrom(TOKENAUTH_TOKENS).where(TOKENAUTH_TOKENS.UID.eq(99)).execute();
			dsl.deleteFrom(USERS).where(USERS.UID.eq(99)).execute();
		}
	}

	@Test
	void sessionSchlaegtTokenEinesAnderenNutzers() {
		mitSession("sid-nutzer-1", 2, () -> {
			assertNutzer(whoami(null, "sid-nutzer-1"), 2, "nutzer", Anmeldeweg.SESSION, Rolle.NUTZER);
			assertNutzer(whoami("devtokenmadmin", "sid-nutzer-1"), 2, "nutzer", Anmeldeweg.SESSION, Rolle.NUTZER);
			// wie Drupal: bei gültiger Session wird der Token gar nicht geprüft
			assertNutzer(whoami("gibtsnicht", "sid-nutzer-1"), 2, "nutzer", Anmeldeweg.SESSION, Rolle.NUTZER);
		});
	}

	@Test
	void abgelaufeneSessionGiltNichtUndWirdGeloescht() {
		int jetzt = (int) (System.currentTimeMillis() / 1000);
		int abgelaufen = jetzt - (int) DrupalSessions.COOKIE_LAUFZEIT.toSeconds() - 60;
		mitSession("sid-alt", 2, abgelaufen, () -> {
			assertThat(whoami(null, "sid-alt").anmeldeweg()).isEqualTo(Anmeldeweg.ANONYM);
			assertNutzer(whoami("devtokenmadmin", "sid-alt"), 4, "madmin", Anmeldeweg.TOKEN, Rolle.ADMIN, Rolle.NUTZER);
		});
		mitSession("sid-fast-30-tage", 2, abgelaufen + 120, () ->
				assertNutzer(whoami(null, "sid-fast-30-tage"), 2, "nutzer", Anmeldeweg.SESSION, Rolle.NUTZER));

		mitSession("sid-weg", 2, abgelaufen, () -> mitSession("sid-bleibt", 2, () -> {
			assertThat(sessions.abgelaufeneLoeschen()).isGreaterThanOrEqualTo(1);
			assertThat(dsl.fetchExists(SESSIONS, SESSIONS.SID.eq("sid-weg"))).isFalse();
			assertThat(dsl.fetchExists(SESSIONS, SESSIONS.SID.eq("sid-bleibt"))).isTrue();
		}));
	}

	@Test
	void unbekannteSessionFaelltAufTokenZurueck() {
		assertNutzer(whoami("devtokenmadmin", "sid-unbekannt"), 4, "madmin", Anmeldeweg.TOKEN, Rolle.ADMIN, Rolle.NUTZER);
		assertThat(whoami(null, "sid-unbekannt").anmeldeweg()).isEqualTo(Anmeldeweg.ANONYM);
	}

	@Test
	void anonymeSessionUndGesperrterNutzerSindKeineAnmeldung() {
		// Drupal legt auch für anonyme Besucher Session-Zeilen mit uid 0 an
		mitSession("sid-anonym", 0, () -> assertThat(whoami(null, "sid-anonym").anmeldeweg()).isEqualTo(Anmeldeweg.ANONYM));

		dsl.update(USERS).set(USERS.STATUS, (short) 0).where(USERS.UID.eq(3)).execute();
		try {
			mitSession("sid-gesperrt", 3, () -> assertThat(whoami(null, "sid-gesperrt").anmeldeweg()).isEqualTo(Anmeldeweg.ANONYM));
			assertThat(get("/ebox/internal/whoami?token=devtokenuploader", null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		}
		finally {
			dsl.update(USERS).set(USERS.STATUS, (short) 1).where(USERS.UID.eq(3)).execute();
		}
	}

	@Test
	void cookieAndererUmgebungZaehltNicht() {
		mitSession("sid-nutzer-2", 2, () -> {
			ResponseEntity<Antwort> antwort = client.get().uri("/ebox/internal/whoami")
					.header("Cookie", "SESSae12b7521cd9b8c8902e1282185d1b67=sid-nutzer-2")
					.retrieve().toEntity(Antwort.class);
			assertThat(antwort.getBody().anmeldeweg()).isEqualTo(Anmeldeweg.ANONYM);
		});
	}

	@Test
	void anonymOhneAlles() {
		Antwort antwort = whoami(null, null);
		assertThat(antwort.uid()).isZero();
		assertThat(antwort.rollen()).isEmpty();
		assertThat(antwort.anmeldeweg()).isEqualTo(Anmeldeweg.ANONYM);
	}

	@Test
	void antwortEnthaeltNurDieVorgesehenenFelder() {
		String json = client.get().uri("/ebox/internal/whoami").retrieve().body(String.class);
		assertThat(json).isEqualTo("{\"uid\":0,\"name\":\"\",\"rollen\":[],\"anmeldeweg\":\"ANONYM\"}");
	}

	@Test
	void tokenErscheintNichtImLog(CapturedOutput output) {
		whoami("devtokennutzer", null);
		get("/ebox/internal/whoami?token=falschertoken42", null);

		assertThat(output.getAll())
				.doesNotContain("devtokennutzer")
				.doesNotContain("falschertoken42")
				// Nachweis, dass die Stellen tatsächlich geloggt und maskiert wurden
				.contains("token=***")
				.contains("\"token\" = '***'");
	}

	private Antwort whoami(String token, String sessionId) {
		ResponseEntity<Antwort> antwort = get(token == null ? "/ebox/internal/whoami" : "/ebox/internal/whoami?token=" + token, sessionId);
		assertThat(antwort.getStatusCode()).isEqualTo(HttpStatus.OK);
		return antwort.getBody();
	}

	private ResponseEntity<Antwort> get(String uri, String sessionId) {
		var request = client.get().uri(uri);
		if (sessionId != null) {
			request = request.header("Cookie", SESSION_COOKIE + "=" + sessionId);
		}
		return request.retrieve().toEntity(Antwort.class);
	}

	private void mitSession(String sid, int uid, Runnable test) {
		mitSession(sid, uid, (int) (System.currentTimeMillis() / 1000), test);
	}

	private void mitSession(String sid, int uid, int zeitstempel, Runnable test) {
		dsl.insertInto(SESSIONS).set(SESSIONS.UID, uid).set(SESSIONS.SID, sid)
				.set(SESSIONS.HOSTNAME, "127.0.0.1").set(SESSIONS.TIMESTAMP, zeitstempel).execute();
		try {
			test.run();
		}
		finally {
			dsl.deleteFrom(SESSIONS).where(SESSIONS.SID.eq(sid)).execute();
		}
	}

	private static void assertNutzer(Antwort antwort, int uid, String name, Anmeldeweg anmeldeweg, Rolle... rollen) {
		assertThat(antwort.uid()).isEqualTo(uid);
		assertThat(antwort.name()).isEqualTo(name);
		assertThat(antwort.anmeldeweg()).isEqualTo(anmeldeweg);
		assertThat(antwort.rollen()).containsExactlyInAnyOrder(rollen);
	}
}
