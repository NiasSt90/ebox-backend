package de.zero.ebox.legacy;

import static org.assertj.core.api.Assertions.assertThat;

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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(SeededLegacyDatabaseTestConfiguration.class)
class ArtistPflegeIntegrationTest {

	static final FakeKeycloak KEYCLOAK = new FakeKeycloak();

	@DynamicPropertySource
	static void konfiguration(DynamicPropertyRegistry registry) {
		registry.add("ebox.keycloak.issuer", KEYCLOAK::issuer);
	}

	@Autowired
	DSLContext dsl;

	@LocalServerPort
	int port;

	RestClient client;

	final JsonMapper mapper = JsonMapper.builder().build();

	String uploader;

	String admin;

	@BeforeEach
	void setUp() {
		client = RestClient.builder().baseUrl("http://localhost:" + port)
				.defaultStatusHandler(status -> true, (request, response) -> {
				})
				.build();
		uploader = KEYCLOAK.token(3, "nutzer", "uploader");
		admin = KEYCLOAK.token(4, "nutzer", "admin");
	}

	@AfterEach
	void aufraeumen() {
		for (String tabelle : List.of("node_comment_statistics", "node_revisions", "mischungxl_artist_nodes")) {
			dsl.query("DELETE FROM " + tabelle + " WHERE nid > 2020").execute();
		}
		dsl.query("DELETE FROM node WHERE nid > 2020").execute();
		dsl.query("""
				UPDATE mischungxl_artist_nodes SET name = 'tide machine', aliases = '{}', artisttype = 'normal', country = '',
				       lastfm_artistname = '', lastfm_nexttry = 2000000000, lastfm_errorcount = 0 WHERE nid = 1005""").execute();
		dsl.query("UPDATE node SET title = 'tide machine' WHERE nid = 1005").execute();
		dsl.query("UPDATE node_revisions SET title = 'tide machine' WHERE nid = 1005").execute();
		dsl.query("UPDATE mischungxl_nodes SET need_update = false").execute();
		dsl.query("DELETE FROM term_node WHERE nid = 1005").execute();
		dsl.query("INSERT INTO term_node (nid, vid, tid) VALUES (1005, 1005, 29)").execute();
	}

	@Test
	void anlegenAlsUploader() {
		JsonNode artist = json(post("/js-api/mischungxl/artistanlegen", uploader, "{\"name\":\"Neue Welle\"}"));
		assertThat(artist.path("name").asString()).isEqualTo("neue welle");
		assertThat(artist.path("artisttype").asString()).isEqualTo("normal");
		assertThat(dsl.resultQuery("SELECT uid FROM node WHERE nid = ?", artist.path("nid").asInt()).fetchOne(0, Integer.class))
				.isEqualTo(3);

		assertThat(post("/js-api/mischungxl/artistanlegen", uploader, "{\"name\":\"dj nova\"}").getStatusCode().value())
				.as("Alias von nova kestrel").isEqualTo(406);
		assertThat(post("/js-api/mischungxl/artistanlegen", uploader, "{\"name\":\"house\"}").getStatusCode().value())
				.as("Genre").isEqualTo(406);
		assertThat(post("/js-api/mischungxl/artistanlegen", uploader, "{\"name\":\"ab\"}").getStatusCode().value()).isEqualTo(406);
		assertThat(post("/js-api/mischungxl/artistbearbeiten?nid=1005", uploader, "{\"name\":\"x\"}").getStatusCode().value())
				.as("Bearbeiten nur Admin").isEqualTo(403);
	}

	@Test
	void bearbeitenMitFolgen() {
		ResponseEntity<String> antwort = post("/js-api/mischungxl/artistbearbeiten?nid=1005", admin, """
				{"name":"Tide Machines","aliases":["The Tide", " tide m "],"country":"nl","lastfm_artistname":"Tide Machines"}""");
		assertThat(antwort.getStatusCode().value()).isEqualTo(200);
		JsonNode a = json(antwort);
		assertThat(a.path("name").asString()).isEqualTo("tide machines");
		assertThat(a.path("aliases").toString()).isEqualTo("[\"the tide\",\"tide m\"]");
		assertThat(a.path("country").asString()).isEqualTo("nl");
		assertThat(a.path("lastfm_nexttry").asInt()).as("Namen geändert: sofort abgleichen").isZero();
		assertThat(dsl.resultQuery("SELECT title FROM node WHERE nid = 1005").fetchOne(0, String.class)).isEqualTo("tide machines");

		assertThat(post("/js-api/mischungxl/artistbearbeiten?nid=1005", admin, "{\"aliases\":[\"dj nova\"]}").getStatusCode()
				.value()).as("Alias eines anderen Artists").isEqualTo(406);
		assertThat(post("/js-api/mischungxl/artistbearbeiten?nid=1005", admin, "{\"aliases\":[\"señor\"]}").getStatusCode()
				.value()).as("sonst löscht die Bereinigung den Artist").isEqualTo(406);
		assertThat(post("/js-api/mischungxl/artistbearbeiten?nid=1005", admin, "{\"artisttype\":\"böse\"}").getStatusCode()
				.value()).isEqualTo(406);
		assertThat(post("/js-api/mischungxl/artistbearbeiten?nid=999999", admin, "{}").getStatusCode().value()).isEqualTo(404);
		assertThat(json(get("/js-api/mischungxl/artist?nid=1005", admin)).path("country").asString()).isEqualTo("nl");
	}

	@Test
	void genresUndAehnlicheImDialog() {
		JsonNode nova = json(get("/js-api/mischungxl/artist?nid=1001", admin));
		assertThat(nova.path("genres").toString()).isEqualTo("[20,123]");
		assertThat(nova.path("similar_artists").toString()).isEqualTo("[{\"nid\":1004,\"name\":\"ilka sommer\",\"match\":0.81}]");

		JsonNode a = json(post("/js-api/mischungxl/artistbearbeiten?nid=1005", admin, "{\"genres\":[20,17]}"));
		assertThat(a.path("genres").toString()).isEqualTo("[17,20]");
		assertThat(a.path("lastfm_nexttry").asInt()).as("Genres geändert: wie Drupal relevant").isZero();
		assertThat(dsl.resultQuery("SELECT count(*) FROM mischungxl_nodes WHERE need_update AND artistnids && '{1005}'")
				.fetchOne(0, Integer.class)).as("Sets übernehmen die Genres bei der Neuerkennung").isPositive();
		assertThat(post("/js-api/mischungxl/artistbearbeiten?nid=1005", admin, "{\"genres\":[144]}").getStatusCode().value())
				.as("Tag, kein Genre").isEqualTo(406);
		dsl.query("INSERT INTO term_node (nid, vid, tid) VALUES (1005, 1005, 144)").execute();
		assertThat(json(post("/js-api/mischungxl/artistbearbeiten?nid=1005", admin, "{\"genres\":[]}")).path("genres").toString())
				.isEqualTo("[]");
		assertThat(dsl.resultQuery("SELECT tid FROM term_node WHERE nid = 1005").fetch(0, Integer.class)).as("Tags bleiben")
				.containsExactly(144);
	}

	@Test
	void blacklistMarkiertSetsZurNeuerkennung() {
		post("/js-api/mischungxl/artistbearbeiten?nid=1005", admin, "{\"artisttype\":\"blacklisted\"}");

		assertThat(dsl.resultQuery("SELECT count(*) FROM mischungxl_nodes WHERE need_update AND artistnids && '{1005}'")
				.fetchOne(0, Integer.class)).isPositive();
	}

	private ResponseEntity<String> post(String pfad, String jwt, String body) {
		return client.post().uri(pfad).header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt)
				.contentType(MediaType.APPLICATION_JSON).body(body).retrieve().toEntity(String.class);
	}

	private ResponseEntity<String> get(String pfad, String jwt) {
		return client.get().uri(pfad).header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt).retrieve().toEntity(String.class);
	}

	private JsonNode json(ResponseEntity<String> antwort) {
		return mapper.readTree(antwort.getBody());
	}
}
