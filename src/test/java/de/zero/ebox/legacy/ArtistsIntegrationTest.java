package de.zero.ebox.legacy;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.client.RestClient;

import de.zero.ebox.SeededLegacyDatabaseTestConfiguration;

/** {@code GET js-api/mischungxl/artists} gegen den Seed (djid 1 = nova kestrel, 6 = quarzwerk, 7 = oskar brandt). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(SeededLegacyDatabaseTestConfiguration.class)
class ArtistsIntegrationTest {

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
	void sucheNamensanfangZuerst() {
		assertThat(get("s=O")).extracting(a -> a.get("name")).as("„o“ am Anfang vor „o“ im Namen")
				.startsWith("oskar brandt").contains("nova kestrel", "velvet orbit");
		assertThat(get("s=kest").getFirst()).containsEntry("djid", 1).containsEntry("nid", 1001).containsEntry("name", "nova kestrel");
		assertThat(get("s=%25")).as("% wörtlich").isEmpty();
		assertThat(get("s=")).isEmpty();
	}

	@Test
	void nachDjids() {
		assertThat(get("djid[]=7&djid[]=1&djid[]=abc")).extracting(a -> a.get("djid")).containsExactly(1, 7);
	}

	@Test
	void anonymOhneRecht() {
		assertThat(client.get().uri("/js-api/mischungxl/artists?s=a").retrieve().toBodilessEntity().getStatusCode().value()).isEqualTo(403);
	}

	private List<Map<String, Object>> get(String query) {
		return client.get().uri("/js-api/mischungxl/artists?" + query + "&token=devtokennutzer").retrieve()
				.toEntity(new ParameterizedTypeReference<List<Map<String, Object>>>() {
				}).getBody();
	}
}
