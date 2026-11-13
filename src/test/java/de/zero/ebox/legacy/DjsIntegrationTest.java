package de.zero.ebox.legacy;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import de.zero.ebox.SeededLegacyDatabaseTestConfiguration;

/** {@code djs} und der Querschnitt der Legacy-Schicht gegen den Seed (Artists aktiver Sets: 1001–1009). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(SeededLegacyDatabaseTestConfiguration.class)
class DjsIntegrationTest {

	@LocalServerPort
	int port;

	RestClient client;

	@BeforeEach
	void setUp() {
		client = RestClient.builder().baseUrl("http://localhost:" + port)
				.defaultStatusHandler(status -> true, (request, response) -> {
				})
				.build();
	}

	@Test
	void alleNamenAlphabetisch() {
		assertThat(djs("s=&perpage=200").getBody()).isEqualTo("""
				[{"djname":"halden frost"},{"djname":"ilka sommer"},{"djname":"marlo venn"},{"djname":"mira solenne"},\
				{"djname":"nova kestrel"},{"djname":"oskar brandt"},{"djname":"quarzwerk"},{"djname":"tide machine"},\
				{"djname":"velvet orbit"}]""");
	}

	@Test
	void praefixUndPlatzhalter() {
		assertThat(djs("s=M").getBody()).isEqualTo("[{\"djname\":\"marlo venn\"},{\"djname\":\"mira solenne\"}]");
		assertThat(djs("s=_a").getBody()).isEqualTo("[{\"djname\":\"halden frost\"},{\"djname\":\"marlo venn\"}]");
		assertThat(djs("s=radio").getBody()).as("Artist ohne aktives Set").isEqualTo("[]");
	}

	@Test
	void paginierungWieDrupal() {
		assertThat(djs("s=&perpage=2&page=1").getBody()).isEqualTo("[{\"djname\":\"marlo venn\"},{\"djname\":\"mira solenne\"}]");
		assertThat(djs("s=&perpage=2&page=99").getBody()).as("letzte Seite").isEqualTo("[{\"djname\":\"velvet orbit\"}]");
		assertThat(djs("s=&perpage=-1").getBody()).isEqualTo("[]");
		assertThat(djs("s=&perpage=0").getBody()).isEqualTo("[]");
		assertThat(djs("s=&perpage=abc").getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
		assertThat(djs("s=&perpage=2.5&page=1").getBody()).isEqualTo("[{\"djname\":\"marlo venn\"},{\"djname\":\"mira solenne\"}]");
	}

	@Test
	void pflichtargumentNurAusDemQueryString() {
		ResponseEntity<String> ohne = djs("");
		assertThat(ohne.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(ohne.getBody()).isNull();

		ResponseEntity<String> imBody = client.post().uri("/js-api/mischungxl/djs")
				.contentType(MediaType.APPLICATION_FORM_URLENCODED).body("s=m")
				.retrieve().toEntity(String.class);
		assertThat(imBody.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void jsonSuffixUndContentType() {
		ResponseEntity<String> antwort = client.post().uri("/js-api/mischungxl/djs.json?s=q").retrieve().toEntity(String.class);
		assertThat(antwort.getBody()).isEqualTo("[{\"djname\":\"quarzwerk\"}]");
		assertThat(antwort.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
	}

	@Test
	void tokenWirdImmerGeprueft() {
		assertThat(djs("s=q&token=devtokennutzer").getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(djs("s=q&token=falsch").getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(djs("s=q&token").getStatusCode()).as("leerer Token").isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test
	void corsWieApache() {
		ResponseEntity<String> preflight = client.method(HttpMethod.OPTIONS).uri("/js-api/mischungxl/djs")
				.header("Origin", "https://app.example").header("Access-Control-Request-Method", "POST")
				.retrieve().toEntity(String.class);
		assertThat(preflight.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(preflight.getHeaders().get("Access-Control-Allow-Origin")).containsExactly("*");
		assertThat(preflight.getHeaders().getFirst("Access-Control-Allow-Methods")).isEqualTo("POST, GET, OPTIONS, DELETE, PUT");

		assertThat(djs("").getHeaders().get("Access-Control-Allow-Origin")).as("auch bei Fehlern").containsExactly("*");
	}

	private ResponseEntity<String> djs(String query) {
		return client.post().uri("/js-api/mischungxl/djs" + (query.isEmpty() ? "" : "?" + query)).retrieve().toEntity(String.class);
	}
}
