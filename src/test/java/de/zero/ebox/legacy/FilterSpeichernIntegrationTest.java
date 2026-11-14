package de.zero.ebox.legacy;

import static org.assertj.core.api.Assertions.assertThat;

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

/** editfilter/deletefilter: legt nur eigene Filter an und löscht sie wieder (Seed-Filter 1–5 bleiben). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(SeededLegacyDatabaseTestConfiguration.class)
class FilterSpeichernIntegrationTest {

	@LocalServerPort
	int port;

	@Autowired
	DSLContext dsl;

	RestClient client;

	@BeforeEach
	void setUp() {
		client = RestClient.builder().baseUrl("http://localhost:" + port)
				.defaultStatusHandler(status -> true, (request, response) -> {
				})
				.build();
	}

	@Test
	@SuppressWarnings("unchecked")
	void anlegenAendernLoeschen() {
		Map<String, Object> neu = post("editfilter?filtername=Test&genre[]=20&djs[]=1&notheard=1&is_preset=1&token=devtokennutzer");
		assertThat(neu).containsEntry("successful", true);
		Map<String, Object> filter = (Map<String, Object>) neu.get("filter");
		int filterid = (Integer) filter.get("filterid");
		assertThat(filter).containsEntry("filtername", "Test").containsEntry("is_preset", false).containsEntry("notheard", true);
		assertThat(filter.get("djs")).asList().containsExactly(1);
		assertThat(dsl.resultQuery("SELECT is_preset, artistnids, uid FROM mischungxl_filter WHERE filterid = ?", filterid).fetchOne()
				.intoList()).as("kein Preset für Nicht-Admins; djid 1 = artistnid 1001").containsExactly(false, new Integer[] { 1001 }, 2);

		Map<String, Object> geaendert = post("editfilter?filterid=" + filterid + "&filtername=Neu&token=devtokennutzer");
		assertThat((Map<String, Object>) geaendert.get("filter")).containsEntry("filtername", "Neu").containsEntry("notheard", true);

		Map<String, Object> ersetzt = post("editfilter?filterid=" + filterid + "&filtername=Neu&ersetzen=1&s=deep&token=devtokennutzer");
		assertThat((Map<String, Object>) ersetzt.get("filter")).as("ersetzen: alte Kriterien weg")
				.containsEntry("s", "deep").containsEntry("notheard", null).containsEntry("genre", null).containsEntry("djs", null);

		assertThat(post("deletefilter?filterid=" + filterid + "&token=devtokenmadmin")).as("fremd: Drupal 500").isNull();
		assertThat(post("deletefilter?filterid=1&token=devtokennutzer")).containsEntry("successful", false);
		assertThat(post("deletefilter?filterid=" + filterid + "&token=devtokennutzer")).containsEntry("successful", true);
		assertThat(dsl.resultQuery("SELECT count(*) FROM mischungxl_filter WHERE filterid = ?", filterid).fetchOne(0, Integer.class)).isZero();
	}

	private Map<String, Object> post(String pfad) {
		return client.post().uri("/js-api/mischungxl/" + pfad).retrieve().toEntity(new ParameterizedTypeReference<Map<String, Object>>() {
		}).getBody();
	}
}
