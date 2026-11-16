package de.zero.ebox.legacy;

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

/** Set-Pflege (E6/11) mit Keycloak-JWTs: uploader (uid 3, Sets 2013–2017), madmin (uid 4, Admin), nutzer (uid 2). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(SeededLegacyDatabaseTestConfiguration.class)
class SetPflegeIntegrationTest {

	static final FakeKeycloak KEYCLOAK = new FakeKeycloak();

	static final Path STORAGE;

	static {
		try {
			STORAGE = Files.createTempDirectory("setpflege");
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	@DynamicPropertySource
	static void konfiguration(DynamicPropertyRegistry registry) {
		registry.add("ebox.keycloak.issuer", KEYCLOAK::issuer);
		registry.add("ebox.storage.root", STORAGE::toString);
		registry.add("ebox.upload.max-groesse", () -> "100KB");
	}

	@Autowired
	DSLContext dsl;

	@Autowired
	SetHerkunft herkunft;

	@LocalServerPort
	int port;

	RestClient client;

	final JsonMapper mapper = JsonMapper.builder().build();

	String uploader;

	String admin;

	String nutzer;

	@BeforeEach
	void setUp() {
		client = RestClient.builder().baseUrl("http://localhost:" + port)
				.defaultStatusHandler(status -> true, (request, response) -> {
				})
				.build();
		uploader = KEYCLOAK.token(3, "nutzer", "uploader");
		admin = KEYCLOAK.token(4, "nutzer", "admin");
		nutzer = KEYCLOAK.token(2, "nutzer");
	}

	@AfterEach
	void aufraeumen() {
		for (String tabelle : List.of("term_node", "node_comment_statistics", "node_revisions", "mischungxl_nodes_tracks",
				"mischungxl_nodes")) {
			dsl.query("DELETE FROM " + tabelle + " WHERE nid > 2020").execute();
		}
		dsl.query("DELETE FROM node WHERE nid > 2020").execute();
		dsl.query("DELETE FROM ebox.set_herkunft").execute();
		dsl.query("UPDATE node SET status = 1 WHERE nid BETWEEN 2001 AND 2019").execute();
		dsl.query("UPDATE node SET status = 0 WHERE nid = 2020").execute();
		dsl.query("UPDATE mischungxl_nodes SET need_update = false").execute();
		dsl.query("""
				UPDATE mischungxl_nodes SET fulltitle = 'Ilka Sommer - Sommerterrasse Mix', replacetitle = '${1004} - sommerterrasse mix',
				       artistnids = '{1004}', taxonomy_by_dj = true WHERE nid = 2013""").execute();
		dsl.query("UPDATE node SET title = 'ilka sommer - sommerterrasse mix' WHERE nid = 2013").execute();
	}

	@Test
	void hochladenAnlegenScannenSichtbar() throws IOException {
		ResponseEntity<String> angelegt = post("/js-api/mischungxl/setanlegen", uploader,
				"{\"title\":\"Quarzwerk - Werkhalle Live 2026-10-31\"}");
		assertThat(angelegt.getStatusCode().value()).isEqualTo(200);
		JsonNode set = json(angelegt);
		int nid = set.path("nid").asInt();
		assertThat(set.path("status").asString()).isEqualTo("0");
		assertThat(set.path("title").asString()).isEqualTo("quarzwerk - werkhalle live");
		assertThat(herkunft.herkunft(nid)).contains(SetHerkunft.Herkunft.UPLOAD);
		assertThat(herkunft.unfertig(nid)).isTrue();
		assertThat(set.path("pflege").path("unfertig").asBoolean()).isTrue();
		assertThat(set.path("pflege").path("deaktiviert").asBoolean()).isFalse();
		assertThat(set.path("pflege").path("taxonomy_by_dj").asBoolean()).isTrue();
		assertThat(json(get("/js-api/mischungxl/setpflege?nid=2013", uploader)).path("pflege").path("herkunft").isNull()).isTrue();
		assertThat(get("/js-api/mischungxl/setpflege?nid=2001", uploader).getStatusCode().value()).isEqualTo(403);

		JsonNode leer = json(post("/js-api/mischungxl/trackscan?nid=" + nid, uploader, null));
		assertThat(leer.path("tracks").asInt()).isZero();
		assertThat(herkunft.unfertig(nid)).as("ohne Track bleibt es unfertig").isTrue();

		Path verzeichnis = Files.createDirectories(STORAGE.resolve("nodes/" + nid));
		try (InputStream in = getClass().getResourceAsStream("/audio/cbr128.mp3")) {
			Files.copy(in, verzeichnis.resolve("teil1.mp3"));
		}
		JsonNode scan = json(post("/js-api/mischungxl/trackscan?nid=" + nid, uploader, null));
		assertThat(scan.path("tracks").asInt()).isEqualTo(1);
		assertThat(scan.path("art").asString()).isEqualTo("single");
		assertThat(scan.path("set").path("status").asString()).isEqualTo("1");
		assertThat(herkunft.unfertig(nid)).isFalse();

		JsonNode meine = json(get("/js-api/mischungxl/meinesets", uploader));
		assertThat(meine.findValuesAsString("nid")).contains(String.valueOf(nid), "2013", "2017").doesNotContain("2001");
	}

	@Test
	void bearbeitenEigenesSet() {
		ResponseEntity<String> antwort = post("/js-api/mischungxl/setbearbeiten?nid=2013", uploader,
				"{\"title\":\"Quarzwerk - Sommerterrasse Mix\",\"taxonomy_by_dj\":false,\"genres\":[117]}");
		assertThat(antwort.getStatusCode().value()).isEqualTo(200);
		assertThat(dsl.resultQuery("SELECT artistnids::text, fulltitle, taxonomy_by_dj FROM mischungxl_nodes WHERE nid = 2013")
				.fetchOne().intoList()).containsExactly("{1006}", "Quarzwerk - Sommerterrasse Mix", false);
		assertThat(dsl.resultQuery("""
				SELECT td.tid FROM term_node tn JOIN node n ON n.vid = tn.vid JOIN term_data td USING (tid)
				 WHERE n.nid = 2013 AND td.vid = 2""").fetch(0, Integer.class)).containsExactly(117);

		assertThat(post("/js-api/mischungxl/setbearbeiten?nid=2013", uploader, "{\"genres\":[167]}").getStatusCode().value())
				.as("tid 167 ist der Tag 'set', kein Genre").isEqualTo(406);
		assertThat(post("/js-api/mischungxl/setbearbeiten?nid=2013", uploader, "{\"artistnames\":[\"gibt es nicht\"]}")
				.getStatusCode().value()).isEqualTo(406);
	}

	@Test
	void rechte() {
		assertThat(post("/js-api/mischungxl/setbearbeiten?nid=2001", uploader, "{\"title\":\"x - y\"}").getStatusCode().value())
				.as("fremdes Set").isEqualTo(403);
		assertThat(post("/js-api/mischungxl/setanlegen", nutzer, "{\"title\":\"x - y\"}").getStatusCode().value())
				.as("ohne Uploader-Rolle").isEqualTo(403);
		assertThat(client.post().uri("/js-api/mischungxl/setanlegen").contentType(MediaType.APPLICATION_JSON)
				.body("{\"title\":\"x - y\"}").retrieve().toEntity(String.class).getStatusCode().value()).isEqualTo(403);
		assertThat(post("/js-api/mischungxl/setbearbeiten?nid=999999", admin, "{}").getStatusCode().value()).isEqualTo(404);
		assertThat(get("/js-api/mischungxl/deaktiviertesets", uploader).getStatusCode().value()).isEqualTo(403);
		assertThat(post("/js-api/mischungxl/setbearbeiten?nid=2001", admin, "{\"artistdetection_disabled\":false}")
				.getStatusCode().value()).as("Admin darf alles").isEqualTo(200);
	}

	@Test
	void deaktivierenUndReaktivieren() throws IOException {
		Path datei = Files.createDirectories(STORAGE.resolve("nodes/2013")).resolve("bleibt.mp3");
		Files.writeString(datei, "x");

		assertThat(json(post("/js-api/mischungxl/setstatus?nid=2013&status=0", uploader, null)).path("status").asString())
				.isEqualTo("0");
		assertThat(datei).as("Deaktivieren löscht keine Dateien").exists();
		assertThat(post("/js-api/mischungxl/setstatus?nid=2013&status=1", uploader, null).getStatusCode().value())
				.as("Reaktivieren nur Admin").isEqualTo(403);
		assertThat(json(get("/js-api/mischungxl/deaktiviertesets", admin)).findValuesAsString("nid")).contains("2013", "2020");
		assertThat(json(post("/js-api/mischungxl/setstatus?nid=2013&status=1", admin, null)).path("status").asString())
				.isEqualTo("1");
		assertThat(post("/js-api/mischungxl/setstatus?nid=2019&status=1", admin, null).getStatusCode().value())
				.as("ohne Tracks").isEqualTo(406);
	}

	@Test
	void disablesetWieDrupalAberOhneLoeschen() throws IOException {
		Path datei = Files.createDirectories(STORAGE.resolve("nodes/2001")).resolve("listen.mp3");
		Files.writeString(datei, "x");

		JsonNode node = json(post("/js-api/mischungxl/disableset?nid=2001", admin, null));
		assertThat(node.path("status").asString()).isEqualTo("0");
		assertThat(node.path("trackinfo").isArray()).as("Android braucht trackinfo").isTrue();
		assertThat(datei).exists();
		assertThat(post("/js-api/mischungxl/disableset?nid=999999", admin, null).getBody()).isEqualTo("[false]");
		ResponseEntity<String> ohneRecht = post("/js-api/mischungxl/disableset?nid=2002", uploader, null);
		assertThat(ohneRecht.getStatusCode().value()).isEqualTo(401);
		assertThat(ohneRecht.getBody()).isEqualTo("[null]");
		assertThat(json(post("/js-api/mischungxl/forcemp3info?nid=2002", admin, null)).path("nid").asString()).isEqualTo("2002");
	}

	@Test
	void uploadWieImDialog() throws IOException {
		int nid = json(post("/js-api/mischungxl/setanlegen", uploader, "{\"title\":\"Tide Machine - Upload Test\"}"))
				.path("nid").asInt();

		ResponseEntity<String> hochgeladen = upload(nid, "C:\\Musik\\..\\Teil 1.mp3", "/audio/vbr.mp3", uploader);
		assertThat(hochgeladen.getStatusCode().value()).isEqualTo(200);
		assertThat(json(hochgeladen).path("datei").asString()).isEqualTo("Teil 1.mp3");
		assertThat(json(hochgeladen).path("groesse").asLong()).isEqualTo(48908);
		assertThat(STORAGE.resolve("nodes/" + nid + "/Teil 1.mp3")).exists();
		assertThat(upload(nid, "Teil 1.mp3", "/audio/vbr.mp3", uploader).getStatusCode().value()).as("ersetzen").isEqualTo(200);

		assertThat(upload(nid, "bild.jpg", "/audio/vbr.mp3", uploader).getStatusCode().value()).isEqualTo(406);
		assertThat(upload(nid, "gross.mp3", "/audio/cbr128.mp3", uploader).getStatusCode().value()).as("über 100 KB")
				.isEqualTo(413);
		assertThat(upload(2001, "fremd.mp3", "/audio/vbr.mp3", uploader).getStatusCode().value()).isEqualTo(403);
		try (var dateien = Files.list(STORAGE.resolve("nodes/" + nid))) {
			assertThat(dateien.map(p -> p.getFileName().toString())).as("keine Reste").containsExactly("Teil 1.mp3");
		}

		JsonNode scan = json(post("/js-api/mischungxl/trackscan?nid=" + nid, uploader, null));
		assertThat(scan.path("tracks").asInt()).isEqualTo(1);
		assertThat(scan.path("set").path("status").asString()).isEqualTo("1");
	}

	private ResponseEntity<String> upload(int nid, String datei, String ressource, String jwt) throws IOException {
		byte[] daten;
		try (InputStream in = getClass().getResourceAsStream(ressource)) {
			daten = in.readAllBytes();
		}
		return client.post().uri(u -> u.path("/js-api/mischungxl/upload").queryParam("nid", nid).queryParam("datei", datei)
						.build())
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt).contentType(MediaType.APPLICATION_OCTET_STREAM)
				.body(daten).retrieve().toEntity(String.class);
	}

	private ResponseEntity<String> post(String pfad, String jwt, String body) {
		RestClient.RequestBodySpec anfrage = client.post().uri(pfad).header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt);
		if (body != null) {
			anfrage.contentType(MediaType.APPLICATION_JSON).body(body);
		}
		return anfrage.retrieve().toEntity(String.class);
	}

	private ResponseEntity<String> get(String pfad, String jwt) {
		return client.get().uri(pfad).header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt).retrieve().toEntity(String.class);
	}

	private JsonNode json(ResponseEntity<String> antwort) {
		return mapper.readTree(antwort.getBody());
	}
}
