package de.zero.ebox.legacy;

import static de.zero.ebox.db.legacy.Tables.SESSIONS;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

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
import de.zero.ebox.set.SetHerkunft;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Der Ablauf von rssdl ({@code RssFeedDownloader}) gegen ebox-backend: Login per Keycloak (Rollen nutzer + uploader,
 * werden zur Session gemerkt), Set anlegen, Dateien ins Storage, Track-Scan über {@code node/{nid}?forcemp3info},
 * lesen, veröffentlichen.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "ebox.drupal.base-url=https://test.dj-junkies.de")
@Import(SeededLegacyDatabaseTestConfiguration.class)
class RssdlIntegrationTest {

	static final FakeKeycloak KEYCLOAK = new FakeKeycloak();

	static final Path STORAGE;

	static {
		try {
			STORAGE = Files.createTempDirectory("rssdl");
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	@DynamicPropertySource
	static void konfiguration(DynamicPropertyRegistry registry) {
		registry.add("ebox.keycloak.issuer", KEYCLOAK::issuer);
		registry.add("ebox.keycloak.login-client-secret", () -> FakeKeycloak.SECRET);
		registry.add("ebox.storage.root", STORAGE::toString);
	}

	@Autowired
	DSLContext dsl;

	@Autowired
	SetHerkunft herkunft;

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
		KEYCLOAK.konto("rssdl", "rssdl-passwort", 5, "nutzer", "uploader");
		KEYCLOAK.konto("nutzer", "nutzer-passwort", 2, "nutzer");
	}

	@AfterEach
	void aufraeumen() {
		for (String tabelle : List.of("term_node", "node_comment_statistics", "node_revisions", "mischungxl_nodes_tracks",
				"mischungxl_nodes")) {
			dsl.query("DELETE FROM " + tabelle + " WHERE nid > 2020").execute();
		}
		dsl.query("DELETE FROM node WHERE nid > 2020").execute();
		dsl.query("DELETE FROM ebox.set_herkunft").execute();
		dsl.query("DELETE FROM ebox.session_rollen").execute();
		dsl.deleteFrom(SESSIONS).execute();
		dsl.query("UPDATE mischungxl_nodes SET need_update = false").execute();
	}

	@Test
	void ablaufWieRssdl() throws IOException {
		String cookie = login("rssdl", "rssdl-passwort");

		ResponseEntity<String> angelegt = client.post().uri("/js-api/node").header(HttpHeaders.COOKIE, cookie)
				.contentType(MediaType.APPLICATION_JSON)
				.body("""
						{"type":"mischungxl","mxltype":"rss","title":"Nova Kestrel - Deep Session 043","fulltitle":"Nova Kestrel - Deep Session 043",
						 "status":0,"created":1793000000,"setcreatedfield":{"year":2026,"month":11,"day":2},"artistdetection_disabled":0}""")
				.retrieve().toEntity(String.class);
		assertThat(angelegt.getStatusCode().value()).isEqualTo(200);
		int nid = json(angelegt).path("nid").asInt();
		assertThat(json(angelegt).path("uri").asString()).isEqualTo("https://test.dj-junkies.de/js-api/node/" + nid);
		assertThat(herkunft.unfertig(nid)).isTrue();
		assertThat(herkunft.herkunft(nid)).contains(SetHerkunft.Herkunft.IMPORT);

		// rssdl lädt die Dateien direkt ins Storage
		Path verzeichnis = Files.createDirectories(STORAGE.resolve("nodes/" + nid));
		try (InputStream in = getClass().getResourceAsStream("/audio/lang.mp3")) {
			Files.copy(in, verzeichnis.resolve("Deep Session 043.mp3"));
		}
		ResponseEntity<String> scan = client.get().uri("/node/{nid}?forcemp3info", nid).header(HttpHeaders.COOKIE, cookie)
				.retrieve().toEntity(String.class);
		assertThat(scan.getStatusCode().value()).isEqualTo(200);
		assertThat(scan.getBody()).contains("1 Tracks");

		JsonNode node = json(client.get().uri("/js-api/node/{nid}", nid).header(HttpHeaders.COOKIE, cookie).retrieve()
				.toEntity(String.class));
		assertThat(node.path("status").asString()).isEqualTo("0");
		assertThat(node.path("trackinfo").isArray()).isTrue();
		assertThat(node.path("trackinfo").path(0).path("downloadfilename").asString())
				.isEqualTo("nova kestrel - deep session 043 2026-11-02.mp3");
		assertThat(node.path("title").asString()).isEqualTo("nova kestrel - deep session 043");

		((tools.jackson.databind.node.ObjectNode) node).put("status", 1);
		ResponseEntity<String> veroeffentlicht = client.put().uri("/js-api/node/{nid}", nid)
				.header(HttpHeaders.COOKIE, cookie).contentType(MediaType.APPLICATION_JSON).body(node.toString())
				.retrieve().toEntity(String.class);
		assertThat(veroeffentlicht.getStatusCode().value()).isEqualTo(200);
		assertThat(json(veroeffentlicht).path("nid").asInt()).isEqualTo(nid);
		assertThat(json(client.get().uri("/js-api/node/{nid}.json", nid).header(HttpHeaders.COOKIE, cookie).retrieve()
				.toEntity(String.class)).path("status").asString()).isEqualTo("1");
		assertThat(herkunft.unfertig(nid)).isFalse();

		// nächster rssdl-Lauf: Aufruf ohne Wert scannt nicht erneut (wie Drupal), mit Wert schon
		Files.copy(verzeichnis.resolve("Deep Session 043.mp3"), verzeichnis.resolve("Deep Session 043 b.mp3"));
		assertThat(client.get().uri("/node/{nid}?forcemp3info", nid).header(HttpHeaders.COOKIE, cookie).retrieve()
				.toEntity(String.class).getBody()).contains("Kein Track-Scan");
		assertThat(client.get().uri("/node/{nid}?forcemp3info=1", nid).header(HttpHeaders.COOKIE, cookie).retrieve()
				.toEntity(String.class).getBody()).contains("2 Tracks");
	}

	@Test
	void anlegenNurAlsUploader() {
		String cookie = login("nutzer", "nutzer-passwort");

		ResponseEntity<String> antwort = client.post().uri("/js-api/node").header(HttpHeaders.COOKIE, cookie)
				.contentType(MediaType.APPLICATION_JSON).body("{\"type\":\"mischungxl\",\"title\":\"x - y\"}")
				.retrieve().toEntity(String.class);
		assertThat(antwort.getStatusCode().value()).isEqualTo(401);
		assertThat(client.post().uri("/js-api/node").contentType(MediaType.APPLICATION_JSON)
				.body("{\"type\":\"mischungxl\",\"title\":\"x - y\"}").retrieve().toEntity(String.class)
				.getStatusCode().value()).as("anonym").isEqualTo(401);
	}

	@Test
	void fehlerWieDrupal() {
		String cookie = login("rssdl", "rssdl-passwort");

		assertThat(post(cookie, "{\"title\":\"x\"}").getStatusCode().value()).as("ohne type").isEqualTo(401);
		ResponseEntity<String> ohneTitel = post(cookie, "{\"type\":\"mischungxl\",\"title\":\"\"}");
		assertThat(ohneTitel.getStatusCode().value()).isEqualTo(406);
		assertThat(json(ohneTitel).path("form_errors").has("title")).isTrue();
		assertThat(client.get().uri("/js-api/node/999999").header(HttpHeaders.COOKIE, cookie).retrieve()
				.toEntity(String.class).getStatusCode().value()).isEqualTo(404);
		assertThat(client.get().uri("/node/999999?forcemp3info").header(HttpHeaders.COOKIE, cookie).retrieve()
				.toEntity(String.class).getStatusCode().value()).isEqualTo(404);
	}

	@Test
	void fremdeUnveroeffentlichteSetsNichtLesbarOderScanbar() {
		String rssdl = login("rssdl", "rssdl-passwort");
		int nid = json(post(rssdl, "{\"type\":\"mischungxl\",\"mxltype\":\"rss\",\"title\":\"Quarzwerk - Probe\",\"status\":0}"))
				.path("nid").asInt();
		String nutzer = login("nutzer", "nutzer-passwort");

		assertThat(client.get().uri("/js-api/node/{nid}", nid).header(HttpHeaders.COOKIE, nutzer).retrieve()
				.toEntity(String.class).getStatusCode().value()).isEqualTo(401);
		assertThat(client.get().uri("/node/{nid}?forcemp3info", nid).header(HttpHeaders.COOKIE, nutzer).retrieve()
				.toEntity(String.class).getStatusCode().value()).isEqualTo(403);
		assertThat(client.put().uri("/js-api/node/{nid}", nid).header(HttpHeaders.COOKIE, nutzer)
				.contentType(MediaType.APPLICATION_JSON).body("{\"status\":1}").retrieve().toEntity(String.class)
				.getStatusCode().value()).isEqualTo(401);
		assertThat(client.get().uri("/js-api/node/2001").header(HttpHeaders.COOKIE, nutzer).retrieve()
				.toEntity(String.class).getStatusCode().value()).as("veröffentlichtes Set").isEqualTo(200);
	}

	@Test
	void alteImportSetsUnterAdminKontoScanbar() {
		String rssdl = login("rssdl", "rssdl-passwort");
		int importSet = json(post(rssdl, "{\"type\":\"mischungxl\",\"mxltype\":\"rss\",\"title\":\"Quarzwerk - Alt\",\"status\":1}"))
				.path("nid").asInt();
		int manuell = json(post(rssdl, "{\"type\":\"mischungxl\",\"title\":\"Quarzwerk - Eigenes\",\"status\":1}"))
				.path("nid").asInt();
		// wie früher: der Import lief unter dem Admin-Konto
		dsl.query("UPDATE node SET uid = 1 WHERE nid IN (?, ?)", importSet, manuell).execute();

		assertThat(client.get().uri("/node/{nid}?forcemp3info", importSet).header(HttpHeaders.COOKIE, rssdl).retrieve()
				.toEntity(String.class).getStatusCode().value()).as("Import-Set des Admins").isEqualTo(200);
		assertThat(client.get().uri("/node/{nid}?forcemp3info", manuell).header(HttpHeaders.COOKIE, rssdl).retrieve()
				.toEntity(String.class).getStatusCode().value()).as("manuelles Set des Admins").isEqualTo(403);
		String nutzer = login("nutzer", "nutzer-passwort");
		assertThat(client.get().uri("/node/{nid}?forcemp3info", importSet).header(HttpHeaders.COOKIE, nutzer).retrieve()
				.toEntity(String.class).getStatusCode().value()).as("ohne Uploader-Rolle").isEqualTo(403);
	}

	private ResponseEntity<String> post(String cookie, String body) {
		return client.post().uri("/js-api/node.json").header(HttpHeaders.COOKIE, cookie)
				.contentType(MediaType.APPLICATION_JSON).body(body).retrieve().toEntity(String.class);
	}

	private String login(String name, String passwort) {
		ResponseEntity<String> antwort = client.post().uri("/js-api/user/login")
				.contentType(MediaType.APPLICATION_FORM_URLENCODED).body("username=" + name + "&password=" + passwort)
				.retrieve().toEntity(String.class);
		assertThat(antwort.getStatusCode().value()).isEqualTo(200);
		return antwort.getHeaders().getFirst(HttpHeaders.SET_COOKIE).split(";")[0];
	}

	private JsonNode json(ResponseEntity<String> antwort) {
		return mapper.readTree(antwort.getBody());
	}
}
