package de.zero.ebox.legacy;

import static de.zero.ebox.db.legacy.Tables.MISCHUNGXL_BOOKMARKS;
import static de.zero.ebox.db.legacy.Tables.MISCHUNGXL_LISTENING;
import static de.zero.ebox.db.legacy.Tables.NODE;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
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
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import de.zero.ebox.SeededLegacyDatabaseTestConfiguration;
import de.zero.ebox.set.SetHerkunft;
import de.zero.ebox.set.SetHerkunft.Herkunft;

/** Endpunkte des Umschalt-Schritts S1 gegen den Seed (aktive Sets 2001–2019, 2020 deaktiviert). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(SeededLegacyDatabaseTestConfiguration.class)
class SetDatenEndpunkteIntegrationTest {

	private static final ParameterizedTypeReference<List<Map<String, Object>>> SETS = new ParameterizedTypeReference<>() {
	};

	@LocalServerPort
	int port;

	@Autowired
	DSLContext dsl;

	@Autowired
	SetHerkunft herkunft;

	RestClient client;

	@BeforeEach
	void setUp() {
		client = RestClient.builder().baseUrl("http://localhost:" + port)
				.defaultStatusHandler(status -> true, (request, response) -> {
				})
				.build();
	}

	@Test
	void getnodesNurAktiveSets() {
		List<Map<String, Object>> sets = getnodes("[2001, 2005, 2020, 1001, 999999]");
		assertThat(sets).extracting(s -> s.get("nid")).containsExactlyInAnyOrder(2001, 2005);
	}

	@Test
	void getnodesLeerHeisstAlle() {
		assertThat(getnodes("[]")).hasSize(19);
		ResponseEntity<List<Map<String, Object>>> ohneBody = client.post().uri("/js-api/mischungxl/getnodes.json")
				.retrieve().toEntity(SETS);
		assertThat(ohneBody.getBody()).hasSize(19);
	}

	@Test
	void getnodesBodyVarianten() {
		assertThat(getnodes("[\"2001\", \"2002\"]")).hasSize(2);
		assertThat(getnodes("[2001, \"x\"]")).as("ungültige nid: Drupal-SQL scheitert").isEmpty();
		assertThat(getnodes("{\"data\": [2001]}")).as("Objekt statt Array").isEmpty();
		assertThat(getnodes("[1,")).as("ungültiges JSON: json_decode() = NULL, also alle").hasSize(19);
		assertThat(getnodes("null")).hasSize(19);
		assertThat(client.post().uri("/js-api/mischungxl/getnodes").contentType(MediaType.TEXT_PLAIN).body("[2001]")
				.retrieve().toEntity(String.class).getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
		assertThat(client.post().uri("/js-api/mischungxl/getnodes?token=devtokennutzer")
				.contentType(MediaType.APPLICATION_FORM_URLENCODED).body("a=2001").retrieve().toEntity(SETS).getBody())
				.as("Formularwerte als nids, token aus dem Query-String zählt nicht mit").hasSize(1);
	}

	@Test
	void modifiedsetsWieDrupal() {
		long jetzt = System.currentTimeMillis() / 1000;
		assertThat(modified("modifiedsets", "since=0")).as("since=0: alle aktiven").hasSize(19).doesNotContain(2020);

		dsl.update(NODE).set(NODE.CHANGED, (int) jetzt).where(NODE.NID.in(2002, 2020)).execute();
		dsl.insertInto(MISCHUNGXL_LISTENING, MISCHUNGXL_LISTENING.ID, MISCHUNGXL_LISTENING.UID, MISCHUNGXL_LISTENING.NID,
						MISCHUNGXL_LISTENING.USERAGENT, MISCHUNGXL_LISTENING.TIMESTAMP)
				.values(900, 3, 2007, "test", (int) jetzt - 3600)
				.values(901, 3, 2008, "test", (int) jetzt - 60)
				.execute();
		dsl.insertInto(MISCHUNGXL_BOOKMARKS, MISCHUNGXL_BOOKMARKS.ID, MISCHUNGXL_BOOKMARKS.UID, MISCHUNGXL_BOOKMARKS.NID,
						MISCHUNGXL_BOOKMARKS.TIMESTAMP)
				.values(900, 2, 2011, (int) jetzt).values(901, 4, 2012, (int) jetzt).execute();
		try {
			String seit = "since=" + (jetzt - 7200) + "&token=devtokennutzer";
			assertThat(modified("modifiedsets", seit))
					.as("geändert (auch deaktiviert), fremder Play älter als 20 min, eigenes Bookmark")
					.containsExactlyInAnyOrder(2002, 2020, 2007, 2011);
		}
		finally {
			dsl.deleteFrom(MISCHUNGXL_LISTENING).where(MISCHUNGXL_LISTENING.ID.in(900, 901)).execute();
			dsl.deleteFrom(MISCHUNGXL_BOOKMARKS).where(MISCHUNGXL_BOOKMARKS.ID.in(900, 901)).execute();
			dsl.update(NODE).set(NODE.CHANGED, NODE.CREATED.plus(120)).where(NODE.NID.in(2002, 2020)).execute();
		}
		assertThat(client.post().uri("/js-api/mischungxl/modifiedsets").retrieve().toEntity(String.class).getStatusCode())
				.isEqualTo(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void modifiedsetsOhneUnfertigeSets() {
		long jetzt = System.currentTimeMillis() / 1000;
		dsl.update(NODE).set(NODE.CHANGED, (int) jetzt).where(NODE.NID.in(2002, 2020)).execute();
		herkunft.anlegen(2020, Herkunft.UPLOAD, true);
		try {
			String seit = "since=" + (jetzt - 60) + "&token=devtokennutzer";
			assertThat(modified("modifiedsets", seit)).as("2020 ist unfertig, nicht deaktiviert").containsExactly(2002);
			assertThat(herkunft.unfertig(2020)).isTrue();
			herkunft.veroeffentlicht(2020);
			assertThat(herkunft.unfertig(2020)).isFalse();
			assertThat(herkunft.herkunft(2020)).contains(Herkunft.UPLOAD);
			assertThat(herkunft.herkunft(2002)).isEmpty();
			assertThat(modified("modifiedsets", seit)).containsExactlyInAnyOrder(2002, 2020);
		}
		finally {
			dsl.query("DELETE FROM ebox.set_herkunft WHERE nid = 2020").execute();
			dsl.update(NODE).set(NODE.CHANGED, NODE.CREATED.plus(120)).where(NODE.NID.in(2002, 2020)).execute();
		}
	}

	@Test
	void modifiedartistsUndArtistinfo() {
		assertThat(modified("modifiedartists", "since=0")).doesNotContain(10).isNotEmpty();
		assertThat(modified("modifiedartists", "since=2000000000")).isEmpty();

		Map<String, Object> perDjid = artistinfo("id=1&nid=0");
		assertThat(perDjid.keySet()).containsExactly("id", "name", "country", "lastfm_artistinfo_timestamp",
				"lastfm_artistinfo", "modified", "nid", "biography", "imageurl", "taxonomy", "similar_artists");
		assertThat(perDjid).containsEntry("nid", 1001).containsEntry("name", "nova kestrel").containsEntry("country", "de");
		assertThat(perDjid.get("lastfm_artistinfo")).isInstanceOf(Map.class);
		assertThat(perDjid.get("similar_artists")).isEqualTo(List.of(Map.of("match", 0.81, "nid", 1004)));
		assertThat(artistinfo("nid=1001")).isEqualTo(perDjid);

		assertThat(client.post().uri("/js-api/mischungxl/artistinfo?id=1&nid=1001").retrieve().body(String.class))
				.isEqualTo("[null]");
		assertThat(client.post().uri("/js-api/mischungxl/artistinfo").retrieve().body(String.class)).isEqualTo("[null]");
		Map<String, Object> unbekannt = artistinfo("id=999");
		assertThat(unbekannt.values()).containsOnlyNulls();
		assertThat(unbekannt).doesNotContainKeys("taxonomy", "similar_artists");
		assertThat(artistinfo("nid=1010").get("lastfm_artistinfo")).as("leeres JSON").isNull();
	}

	private List<Map<String, Object>> getnodes(String json) {
		return client.post().uri("/js-api/mischungxl/getnodes?token=devtokennutzer").contentType(MediaType.APPLICATION_JSON)
				.body(json).retrieve().body(SETS);
	}

	private List<Integer> modified(String endpunkt, String query) {
		Integer[] nids = client.post().uri("/js-api/mischungxl/" + endpunkt + "?" + query).retrieve().body(Integer[].class);
		return Arrays.asList(nids);
	}

	private Map<String, Object> artistinfo(String query) {
		return client.post().uri("/js-api/mischungxl/artistinfo?" + query).retrieve()
				.body(new ParameterizedTypeReference<>() {
				});
	}
}
