package de.zero.ebox.legacy;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.web.client.RestClient;

import de.zero.ebox.SeededLegacyDatabaseTestConfiguration;

/** {@code ebox.legacy.anonym-lesen=false}: anonyme Aufrufe der Legacy-API enden mit 403, angemeldete nicht. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "ebox.legacy.anonym-lesen=false")
@Import(SeededLegacyDatabaseTestConfiguration.class)
class AnonymLesenIntegrationTest {

	@LocalServerPort
	int port;

	@Test
	void anonymAbgewiesen() {
		RestClient client = RestClient.builder().baseUrl("http://localhost:" + port)
				.defaultStatusHandler(status -> true, (request, response) -> {
				})
				.build();
		assertThat(status(client, "/js-api/mischungxl/2001")).isEqualTo(403);
		assertThat(client.post().uri("/js-api/mischungxl/djs?s=a").retrieve().toBodilessEntity().getStatusCode().value()).isEqualTo(403);
		assertThat(status(client, "/js-api/mischungxl/2001?token=devtokennutzer")).isEqualTo(200);
	}

	private static int status(RestClient client, String pfad) {
		return client.get().uri(pfad).retrieve().toBodilessEntity().getStatusCode().value();
	}
}
