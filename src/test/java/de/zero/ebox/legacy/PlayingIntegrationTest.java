package de.zero.ebox.legacy;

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

/** {@code GET js-api/mischungxl/playing}: Seed-Plays sind alt; der Test legt zwei frische an und räumt auf. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(SeededLegacyDatabaseTestConfiguration.class)
class PlayingIntegrationTest {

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
	void laufendePlaysNeuesteZuerst() {
		long jetzt = System.currentTimeMillis() / 1000;
		dsl.execute("INSERT INTO mischungxl_listening (uid, nid, useragent, timestamp) VALUES (2, 2016, 'callerApp', ?), (3, 2017, 'XBMC', ?), (2, 2015, 'alt', ?)",
				jetzt - 60, jetzt - 30, jetzt - 3 * 3600);
		try {
			List<Map<String, Object>> plays = client.get().uri("/js-api/mischungxl/playing?token=devtokennutzer").retrieve()
					.toEntity(new ParameterizedTypeReference<List<Map<String, Object>>>() {
					}).getBody();
			assertThat(plays).extracting(p -> ((Map<String, Object>) p.get("set")).get("nid")).containsExactly(2017, 2016);
			assertThat(plays.getFirst()).containsEntry("name", "uploader").containsEntry("caller", "XBMC").containsEntry("uid", 3);
			assertThat(client.get().uri("/js-api/mischungxl/playing.json").retrieve().toBodilessEntity().getStatusCode().value())
					.as("anonym ohne access mischungxl").isEqualTo(403);
		}
		finally {
			dsl.execute("DELETE FROM mischungxl_listening WHERE nid IN (2015, 2016, 2017) AND timestamp > ?", jetzt - 4 * 3600);
		}
	}
}
