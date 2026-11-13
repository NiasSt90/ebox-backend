package de.zero.ebox.legacy;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import de.zero.ebox.SeededLegacyDatabaseTestConfiguration;

/**
 * vote, playinform, add/delbookmark gegen den Seed. Set 2016 hat keine Votes, Bookmarks oder Plays; die Tests
 * stellen Seed-Zeilen und {@code node.changed} danach wieder her, weil andere Tests sie erwarten.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(SeededLegacyDatabaseTestConfiguration.class)
class SchreibIntegrationTest {

	private static final ParameterizedTypeReference<Map<String, Object>> SET = new ParameterizedTypeReference<>() {
	};

	private static final ParameterizedTypeReference<List<Map<String, Object>>> SETS = new ParameterizedTypeReference<>() {
	};

	@LocalServerPort
	int port;

	@Autowired
	DSLContext dsl;

	RestClient client;

	Integer changed2016;

	@BeforeEach
	void setUp() {
		client = RestClient.builder().baseUrl("http://localhost:" + port)
				.defaultStatusHandler(status -> true, (request, response) -> {
				})
				.build();
		changed2016 = dsl.resultQuery("SELECT changed FROM node WHERE nid = 2016").fetchOne(0, Integer.class);
	}

	@AfterEach
	void aufraeumen() {
		dsl.execute("DELETE FROM nodevote WHERE nid = 2016");
		dsl.execute("DELETE FROM mischungxl_bookmarks WHERE nid = 2016");
		dsl.execute("DELETE FROM mischungxl_listening WHERE nid = 2016");
		dsl.execute("DELETE FROM mischungxl_listening_log WHERE nid = 2016");
		dsl.execute("UPDATE node SET changed = ? WHERE nid = 2016", changed2016);
	}

	@Test
	void voteAbgebenAendernLoeschen() {
		long vorher = System.currentTimeMillis() / 1000;
		Map<String, Object> set = vote("id=2016&vote=4&timestamp=1792600000&token=devtokenmadmin");
		assertThat(votes(set)).containsEntry("my", 4).containsEntry("count", 1);
		assertThat(dsl.resultQuery("SELECT timestamp FROM nodevote WHERE nid = 2016 AND uid = 4").fetchOne(0, Long.class))
				.isEqualTo(1792600000L);
		assertThat(dsl.resultQuery("SELECT changed FROM node WHERE nid = 2016").fetchOne(0, Long.class)).isGreaterThanOrEqualTo(vorher);
		assertThat(votes(vote("id=2016&vote=2&token=devtokenmadmin"))).containsEntry("my", 2);
		assertThat(votes(vote("id=2016&vote=9&token=devtokenmadmin"))).as("ungültig: unverändert").containsEntry("my", 2);
		assertThat(votes(vote("id=2016&token=devtokenmadmin"))).as("ohne vote: löschen").containsEntry("count", 0);
	}

	@Test
	void voteTageslimit() {
		dsl.execute("UPDATE variable SET value = 's:1:\"0\";' WHERE name = 'nodevote_daily_threshold'");
		try {
			assertThat(votes(vote("id=2016&vote=4&token=devtokenmadmin"))).containsEntry("count", 0);
		}
		finally {
			dsl.execute("UPDATE variable SET value = 's:3:\"250\";' WHERE name = 'nodevote_daily_threshold'");
		}
	}

	@Test
	void playinformZaehltWieDrupal() {
		assertThat(play("id=2016&caller=callerApp&timestamp=1792600000&token=devtokenmadmin")).containsExactly(true);
		assertThat(play("id=2016&caller=callerApp&timestamp=1792600600&token=devtokenmadmin")).containsExactly(true);
		assertThat(dsl.resultQuery("SELECT count(*) FROM mischungxl_listening WHERE nid = 2016").fetchOne(0, Integer.class))
				.as("binnen 1 h nur einmal gezählt").isEqualTo(1);
		assertThat(dsl.resultQuery("SELECT count(*) FROM mischungxl_listening_log WHERE nid = 2016").fetchOne(0, Integer.class))
				.as("Protokoll vollständig").isEqualTo(2);
		assertThat(play("id=2016&caller=callerApp&token=devtokenadmin")).as("Superuser").containsExactly(false);
		assertThat(status("/js-api/mischungxl/playinform?id=2016&token=devtokenmadmin")).as("caller fehlt").isEqualTo(401);
	}

	@Test
	void bookmarksHinzufuegenUndEntfernen() {
		List<Map<String, Object>> sets = bookmark("addbookmark?timestamp=1792600000&token=devtokenmadmin", "[2016, 999999]");
		assertThat(sets).singleElement().satisfies(s -> assertThat(s).containsEntry("nid", 2016).containsEntry("bookmarked", true));
		assertThat(bookmark("delbookmark?token=devtokenmadmin", "{\"data\": [2016]}")).singleElement()
				.satisfies(s -> assertThat(s).containsEntry("bookmarked", false));
	}

	@Test
	void anonymeSchreibzugriffeAbgewiesen() {
		assertThat(status("/js-api/mischungxl/vote?id=2016&vote=4")).isEqualTo(403);
		assertThat(status("/js-api/mischungxl/playinform?id=2016&caller=x")).isEqualTo(403);
		assertThat(status("/js-api/mischungxl/addbookmark")).isEqualTo(403);
		assertThat(status("/js-api/mischungxl/delbookmark")).isEqualTo(403);
		assertThat(dsl.resultQuery("SELECT count(*) FROM nodevote WHERE nid = 2016").fetchOne(0, Integer.class)).isZero();
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> votes(Map<String, Object> set) {
		return (Map<String, Object>) set.get("votes");
	}

	private Map<String, Object> vote(String query) {
		return client.post().uri("/js-api/mischungxl/vote?" + query).retrieve().toEntity(SET).getBody();
	}

	private List<Boolean> play(String query) {
		return client.post().uri("/js-api/mischungxl/playinform?" + query).retrieve()
				.toEntity(new ParameterizedTypeReference<List<Boolean>>() {
				}).getBody();
	}

	private List<Map<String, Object>> bookmark(String pfad, String body) {
		ResponseEntity<List<Map<String, Object>>> antwort = client.post().uri("/js-api/mischungxl/" + pfad)
				.contentType(MediaType.APPLICATION_JSON).body(body).retrieve().toEntity(SETS);
		return antwort.getBody();
	}

	private int status(String pfad) {
		return client.post().uri(pfad).retrieve().toBodilessEntity().getStatusCode().value();
	}
}
