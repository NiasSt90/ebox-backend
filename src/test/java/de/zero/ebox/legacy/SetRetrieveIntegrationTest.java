package de.zero.ebox.legacy;

import static de.zero.ebox.db.legacy.Tables.NODEVOTE;
import static de.zero.ebox.db.legacy.Tables.USERS;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.client.RestClient;

import de.zero.ebox.SeededLegacyDatabaseTestConfiguration;

/** {@code GET js-api/mischungxl/{nid}}: Form des {@code Mxlnode} gegen den Seed. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "ebox.drupal.base-url=http://localhost:8080")
@Import(SeededLegacyDatabaseTestConfiguration.class)
class SetRetrieveIntegrationTest {

	@LocalServerPort
	int port;

	@Autowired
	DSLContext dsl;

	RestClient client;

	@BeforeEach
	void setUp() {
		client = RestClient.builder().baseUrl("http://localhost:" + port).build();
	}

	@Test
	void setMitArtistUndKommentar() {
		Map<String, Object> set = retrieve("2001?token=devtokennutzer");
		assertThat(set.keySet()).containsExactly("nid", "uid", "name", "title", "replacetitle", "status", "created",
				"changed", "setcreated", "lastheard", "duration", "taxonomy", "votes", "bookmarked", "trackinfo", "comments",
				"artists", "myplaycount", "allplaycount", "djset", "dj");
		assertThat(set.get("title")).isEqualTo("nova kestrel - deep session 041");
		assertThat(set.get("dj")).isEqualTo(Map.of("id", 1, "name", "nova kestrel", "country", "de",
				"lastfm_artistinfo_timestamp", ((Map<?, ?>) set.get("dj")).get("lastfm_artistinfo_timestamp")));
		assertThat(set.get("artists")).isEqualTo(List.of(Map.of("djid", 1, "artistnid", 1001)));
		@SuppressWarnings("unchecked")
		Map<String, Object> kommentar = (Map<String, Object>) ((List<?>) set.get("comments")).getFirst();
		assertThat(kommentar).doesNotContainKeys("mail", "hostname");
		assertThat(kommentar.get("uri")).isEqualTo("http://localhost:8080/js-api/comments/1");
		assertThat(((Map<?, ?>) set.get("votes")).get("my")).isEqualTo(5);
	}

	@Test
	void djReihenfolgeWieGespeichertHauptDjVorn() {
		// 2004: „Ilka Sommer b2b Nova Kestrel“; gespeichert in Titel-Reihenfolge, nicht nach nid
		Integer[] bisher = dsl.resultQuery("SELECT artistnids FROM mischungxl_nodes WHERE nid = 2004").fetchOne(0, Integer[].class);
		dsl.query("UPDATE mischungxl_nodes SET artistnids = '{1004,1001,1004}' WHERE nid = 2004").execute();
		try {
			Map<String, Object> set = retrieve("2004?token=devtokennutzer");
			assertThat(set.get("artists")).as("Dubletten weg, Reihenfolge bleibt").isEqualTo(List.of(
					Map.of("djid", 4, "artistnid", 1004), Map.of("djid", 1, "artistnid", 1001)));
			assertThat(((Map<?, ?>) set.get("dj")).get("name")).isEqualTo("ilka sommer");
		}
		finally {
			dsl.query("UPDATE mischungxl_nodes SET artistnids = ? WHERE nid = 2004", (Object) bisher).execute();
		}
	}

	@Test
	void ohneArtistFehltDj() {
		Map<String, Object> set = retrieve("2017");
		assertThat(set).doesNotContainKey("dj");
		assertThat(set.get("artists")).isEqualTo(List.of());
	}

	@Test
	void unbekannteNidLiefertLeeresObjekt() {
		Map<String, Object> set = retrieve("999999");
		assertThat(set.get("nid")).isNull();
		assertThat(set.get("title")).isNull();
		assertThat(set.get("trackinfo")).isEqualTo(List.of());
		assertThat(set.get("artists")).isEqualTo(List.of());
		assertThat(set).doesNotContainKey("dj");
		assertThat(retrieve("999999.json")).isEqualTo(set);
	}

	@Test
	void votesWieDrupal() {
		dsl.insertInto(USERS, USERS.UID, USERS.NAME, USERS.PASS, USERS.MAIL, USERS.STATUS)
				.values(900, "komma,name", "", "komma@example.org", (short) 1).execute();
		dsl.insertInto(NODEVOTE, NODEVOTE.UID, NODEVOTE.NID, NODEVOTE.VOTE, NODEVOTE.TIMESTAMP)
				.values(900, 2016, 4, 1792200000).values(3, 2016, 5, 1792200100).values(2, 2016, 5, 1792200200).execute();
		try {
			Map<?, ?> votes = (Map<?, ?>) retrieve("2016").get("votes");
			assertThat(votes.get("avg")).as("round(14/3, 1)").isEqualTo(4.7);
			assertThat(votes.get("count")).isEqualTo(3);
			assertThat(votes.get("my")).isNull();
			@SuppressWarnings("unchecked")
			Map<String, Object> erster = (Map<String, Object>) votes.get("firstgoodvote");
			assertThat(erster).as("Komma im Namen verschiebt die Felder")
					.containsEntry("uid", "900").containsEntry("name", "komma").containsEntry("vote", "name")
					.containsEntry("timestamp", "4");
			// "name" > 3 als String-Vergleich (PHP 8) zählt positiv
			assertThat(votes.get("sum")).isEqualTo(3);
		}
		finally {
			dsl.deleteFrom(NODEVOTE).where(NODEVOTE.NID.eq(2016)).execute();
			dsl.deleteFrom(USERS).where(USERS.UID.eq(900)).execute();
		}
	}

	private Map<String, Object> retrieve(String pfad) {
		return client.get().uri("/js-api/mischungxl/" + pfad).retrieve().body(new ParameterizedTypeReference<>() {
		});
	}
}
