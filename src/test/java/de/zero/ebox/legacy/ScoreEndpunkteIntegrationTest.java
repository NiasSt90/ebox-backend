package de.zero.ebox.legacy;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import de.zero.ebox.SeededLegacyDatabaseTestConfiguration;

/**
 * {@code modifiedscores} und Gewichte beim Lesen gegen die Seed-Scores (Teilwerte je Set:
 * {@code nid·37 % 1000, nid·53 % 1000, nid·11 % 1000, nid·7 % 1000, nid % 97} für nutzer).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(SeededLegacyDatabaseTestConfiguration.class)
class ScoreEndpunkteIntegrationTest {

	private static final ParameterizedTypeReference<List<Map<String, Object>>> LISTE = new ParameterizedTypeReference<>() {
	};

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
	void modifiedscoresSummeDerTeilwerte() {
		List<Map<String, Object>> scores = modifiedscores("since=0&token=devtokennutzer");
		assertThat(scores).hasSize(19);
		assertThat(scores).filteredOn(s -> s.get("nid").equals(2001)).singleElement()
				.satisfies(s -> assertThat(((Number) s.get("score")).intValue()).as("37+53+11+7+61").isEqualTo(169));
		assertThat(scores.getFirst()).containsOnlyKeys("nid", "score");
		assertThat(modifiedscores("since=1792500001&token=devtokennutzer")).isEmpty();
		assertThat(modifiedscores("since=1792500000.json&token=devtokennutzer")).as("(int) und >=").hasSize(19);
		assertThat(modifiedscores("since=0")).as("anonym").isEmpty();
		assertThat(client.post().uri("/js-api/mischungxl/modifiedscores").retrieve().toBodilessEntity().getStatusCode()
				.value()).as("since fehlt").isEqualTo(401);
	}

	@Test
	void gewichteWirkenBeimLesen() {
		dsl.execute("INSERT INTO mischungxl_user_settings (uid, name, value) VALUES (2, 'scoring_vector', '[20,0,0,0,0]')");
		try {
			assertThat(modifiedscores("since=0&token=devtokennutzer")).filteredOn(s -> s.get("nid").equals(2001))
					.singleElement().satisfies(s -> assertThat(((Number) s.get("score")).intValue()).as("37·20/10").isEqualTo(74));
			int bester = IntStream.rangeClosed(2001, 2019).boxed().max(Comparator.comparingInt(n -> n * 37 % 1000)).orElseThrow();
			ResponseEntity<List<Map<String, Object>>> index = client.get()
					.uri("/js-api/mischungxl?score=1&perpage=1&token=devtokennutzer").retrieve().toEntity(LISTE);
			assertThat(index.getBody()).singleElement().satisfies(s -> assertThat(s.get("nid")).isEqualTo(bester));
		}
		finally {
			dsl.execute("DELETE FROM mischungxl_user_settings WHERE uid = 2 AND name = 'scoring_vector'");
		}
	}

	private List<Map<String, Object>> modifiedscores(String query) {
		return client.post().uri("/js-api/mischungxl/modifiedscores?" + query).retrieve().toEntity(LISTE).getBody();
	}
}
