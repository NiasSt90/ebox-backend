package de.zero.ebox.legacy;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import de.zero.ebox.SeededLegacyDatabaseTestConfiguration;

/**
 * Index, filtercheck und getfilters gegen den Seed: je Filterparameter mindestens ein Fall. Seed: aktive
 * Sets 2001–2019 (created aufsteigend), nutzer (uid 2) hat Votes, Bookmarks, Plays und Filter 5.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(SeededLegacyDatabaseTestConfiguration.class)
class FilterEndpunkteIntegrationTest {

	private static final ParameterizedTypeReference<List<Map<String, Object>>> SETS = new ParameterizedTypeReference<>() {
	};

	private static final String NUTZER = "token=devtokennutzer";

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
	void indexOhneFilterNeuesteZuerst() {
		List<Object> nids = index("");
		assertThat(nids).hasSize(19).startsWith(2019, 2018).endsWith(2001);
		assertThat(index("perpage=5&page=1")).containsExactly(2014, 2013, 2012, 2011, 2010);
		assertThat(index("perpage=0")).isEmpty();
		assertThat(index("perpage=-1")).as("negatives LIMIT: Drupal-SQL scheitert").isEmpty();
		assertThat(index("perpage=5abc")).as("LIMIT 5abc: Drupal-SQL scheitert").isEmpty();
		assertThat(status("/js-api/mischungxl?perpage=abc")).as("PHP-TypeError bei page*perpage").isEqualTo(500);
		assertThat(status("/js-api/mischungxl.json")).isEqualTo(200);
	}

	@Test
	void indexLiefertMxlnodes() {
		List<Map<String, Object>> sets = client.get().uri("/js-api/mischungxl?perpage=1&" + NUTZER).retrieve()
				.toEntity(SETS).getBody();
		assertThat(sets).singleElement().satisfies(s -> {
			assertThat(s.get("nid")).isEqualTo(2019);
			assertThat(s).containsKeys("title", "votes", "trackinfo", "comments");
		});
	}

	@Test
	void titelsuche() {
		assertThat(index("s=kellerfunk")).containsExactly(2012, 2002);
		assertThat(index("s=dj nova")).as("Artist-Alias").containsExactly(2015, 2004, 2001);
		assertThat(index("s=northern*204")).containsExactly(2011);
		assertThat(index("s=/radio 20[34]/")).containsExactly(2011, 2003);
		assertThat(index("s=/[/")).as("ungültiger regulärer Ausdruck").isEmpty();
		assertThat(index("s=0")).as("PHP: \"0\" ist falsch").hasSize(19);
		assertThat(index("ns=podcast")).hasSize(17).doesNotContain(2002, 2012);
	}

	@Test
	void genres() {
		assertThat(index("genre[]=118")).as("techno samt Unterbegriffen").containsExactly(2018, 2015, 2012, 2005, 2002);
		assertThat(index("genre[]=118&genre[]=144")).as("Genre UND Tag").isEmpty();
		assertThat(index("genre[]=118&genre[]=29")).as("innerhalb ODER").containsExactly(2018, 2015, 2014, 2012, 2009,
				2005, 2002);
		assertThat(index("genre[]=118&not_genre=1")).hasSize(14);
		assertThat(index("genre[]=118&genre[]=999")).as("unbekannte tid zählt nicht").hasSize(5);
		assertThat(index("genreexclude[]=20")).as("house samt Unterbegriffen ausgeschlossen").hasSize(12)
				.doesNotContain(2001, 2004, 2006, 2013, 2015, 2016, 2017);
	}

	@Test
	void artistsUndUploader() {
		assertThat(index("djs[]=1")).containsExactly(2015, 2004, 2001);
		assertThat(index("djs[]=1&djs[]=6")).containsExactly(2018, 2015, 2005, 2004, 2001);
		assertThat(index("djs[]=999")).as("unbekannte djid: keine Treffer (in Drupal alle)").isEmpty();
		assertThat(index("uid[]=3")).containsExactly(2017, 2016, 2015, 2014, 2013);
		assertThat(index("uid=3,4")).as("roh verkettet wie Drupal").containsExactly(2018, 2017, 2016, 2015, 2014, 2013);
		assertThat(index("uid[]=abc")).as("Drupal-SQL scheitert").isEmpty();
	}

	@Test
	void eigeneDaten() {
		assertThat(index("votings=4&" + NUTZER)).as("Meine Best-Of nach Vote-Zeitpunkt").containsExactly(2013, 2006, 2001);
		assertThat(index("votings=5&" + NUTZER)).as("Fremde Best-Of: nicht selbst bewertet, Schnitt >= 4").isEmpty();
		assertThat(index("votings=5&token=devtokenuploader")).containsExactly(2013, 2006, 2001);
		assertThat(index("votings=1")).hasSize(12);
		assertThat(index("votings=2&" + NUTZER)).as("Drupal sortiert auf eine fehlende Spalte").isEmpty();
		assertThat(index("bookmarked=1&" + NUTZER)).containsExactly(2015, 2009, 2003);
		assertThat(index("bookmarked=1")).as("anonym").isEmpty();
		assertThat(index("lastheard=1&" + NUTZER)).as("nach zuletzt gehört").containsExactly(2013, 2001, 2003);
		assertThat(index("notheard=true&" + NUTZER)).hasSize(16);
		assertThat(index("notvoted=on&" + NUTZER)).hasSize(14);
		assertThat(index("myvotes[]=1&myvotes[]=3&" + NUTZER)).containsExactly(2003, 2002);
		assertThat(index("myvotes[]=0&" + NUTZER)).hasSize(14);
		assertThat(index("myvotes[]=9&" + NUTZER)).as("kein gültiger Wert: Drupal-SQL scheitert").isEmpty();
		assertThat(index("ignore_entries_from_artists_listened_last_x_days=36500&" + NUTZER)).as("ohne Artists 1001, 1003, 1004")
				.hasSize(13).doesNotContain(2001, 2003, 2004, 2011, 2013, 2015);
		assertThat(index("ignore_entries_from_artists_voted_last_x_days=36500&token=devtokenuploader")).as("ohne Artist 1005")
				.hasSize(17).doesNotContain(2009, 2014);
	}

	@Test
	void score() {
		List<Object> nachScore = index("score=1&" + NUTZER);
		assertThat(nachScore).hasSize(19).isNotEqualTo(index(""));
		assertThat(index("score=1")).as("anonym hat keine Scores").isEmpty();
		assertThat(index("entriesperartist=1&" + NUTZER)).as("ein Set je erstem Artist (10 Gruppen)").hasSize(10);
		assertThat(index("entriesperartist=2&" + NUTZER)).hasSize(18);
	}

	@Test
	void gespeicherterFilter() {
		assertThat(index("filterid=5&" + NUTZER)).as("Techno ungehört").containsExactly(2018, 2015, 2012, 2005, 2002);
		assertThat(index("s=filterid:5&" + NUTZER)).containsExactly(2018, 2015, 2012, 2005, 2002);
		assertThat(index("filterid=5&genre[]=20&" + NUTZER)).as("explizite Parameter überschreiben")
				.containsExactly(2017, 2016, 2015, 2006, 2004);
		assertThat(index("filterid=5&notheard=0&genre[]=20&" + NUTZER)).hasSize(7);
		assertThat(index("filterid=2&" + NUTZER)).as("Preset Meine Best-Of").containsExactly(2013, 2006, 2001);
		assertThat(status("/js-api/mischungxl?filterid=5&token=devtokenmadmin")).as("fremder Filter").isEqualTo(500);
		assertThat(status("/js-api/mischungxl?filterid=999")).isEqualTo(500);
		assertThat(status("/js-api/mischungxl?filterid=0")).isEqualTo(500);
		assertThat(index("filterid=abc")).as("ungültige Zahl: kein Filter").hasSize(19);
	}

	@Test
	void filtercheck() {
		assertThat(filtercheck("bookmarked=1&" + NUTZER, "[]")).containsExactly(2015, 2009, 2003);
		assertThat(filtercheck("bookmarked=1&" + NUTZER, "[2003, 2001]")).containsExactly(2003);
		assertThat(filtercheck("bookmarked=1&limit=1&" + NUTZER, "[]")).containsExactly(2015);
		assertThat(filtercheck("bookmarked=1&before=1791519000&" + NUTZER, "[]")).as("before ohne entriesperartist")
				.containsExactly(2003);
		assertThat(filtercheck("entriesperartist=1&before=1791700000&" + NUTZER, "[]")).as("je Artist das Set mit höchstem Score")
				.containsExactly(2011, 2010);
		assertThat(filtercheck("limit=abc", "[]")).isEmpty();
		assertThat(filtercheck("limit=", "[]")).hasSize(19);
		assertThat(filtercheck("", "[2001, \"x\"]")).isEmpty();
		assertThat(filtercheck("", "[2020, 2019]")).as("nur aktive").containsExactly(2019);
	}

	@Test
	void getfilters() {
		Map<String, Object> antwort = getfilters("?" + NUTZER);
		assertThat(antwort).containsEntry("successful", true);
		List<Map<String, Object>> filter = filterListe(antwort);
		assertThat(filter).extracting(f -> f.get("filtername")).containsExactly("Alle Sets", "Empfehlungen",
				"Fremde Best-Of", "Meine Best-Of", "Techno ungehört");
		Map<String, Object> erwartet = new LinkedHashMap<>();
		erwartet.put("s", "");
		erwartet.put("ns", "/ live /");
		erwartet.put("genre", List.of(118));
		erwartet.put("genreexclude", null);
		erwartet.put("not_genre", false);
		erwartet.put("djs", null);
		erwartet.put("uid", null);
		erwartet.put("votings", 0);
		erwartet.put("bookmarked", false);
		erwartet.put("lastheard", false);
		erwartet.put("notheard", true);
		erwartet.put("notvoted", false);
		erwartet.put("score", false);
		erwartet.put("myvotes", null);
		erwartet.put("entriesperartist", 0);
		erwartet.put("filterid", 5);
		erwartet.put("filtername", "Techno ungehört");
		erwartet.put("is_preset", false);
		erwartet.put("ignore_entries_from_artists_voted_last_x_days", 0);
		erwartet.put("ignore_entries_from_artists_listened_last_x_days", 0);
		assertThat(filter.get(4)).as("Schlüssel in Drupals Reihenfolge").containsExactlyEntriesOf(erwartet);
		assertThat(filterListe(getfilters(""))).as("anonym: nur Presets").hasSize(4);
		assertThat(filterListe(getfilters("?id=5&token=devtokenmadmin"))).as("fremder Filter").isEmpty();
		assertThat(filterListe(getfilters("?id=5&" + NUTZER))).hasSize(1);
	}

	private List<Object> index(String query) {
		ResponseEntity<List<Map<String, Object>>> antwort = client.get().uri("/js-api/mischungxl?" + query).retrieve()
				.toEntity(SETS);
		assertThat(antwort.getStatusCode()).isEqualTo(HttpStatus.OK);
		return antwort.getBody().stream().map(s -> s.get("nid")).toList();
	}

	private int status(String pfad) {
		return client.get().uri(pfad).retrieve().toBodilessEntity().getStatusCode().value();
	}

	private List<Integer> filtercheck(String query, String body) {
		ResponseEntity<List<Integer>> antwort = client.post().uri("/js-api/mischungxl/filtercheck?" + query)
				.contentType(MediaType.APPLICATION_JSON).body(body).retrieve().toEntity(new ParameterizedTypeReference<>() {
				});
		assertThat(antwort.getStatusCode()).isEqualTo(HttpStatus.OK);
		return antwort.getBody();
	}

	private Map<String, Object> getfilters(String query) {
		return client.post().uri("/js-api/mischungxl/getfilters" + query).retrieve()
				.toEntity(new ParameterizedTypeReference<Map<String, Object>>() {
				}).getBody();
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> filterListe(Map<String, Object> antwort) {
		return (List<Map<String, Object>>) antwort.get("filters");
	}
}
