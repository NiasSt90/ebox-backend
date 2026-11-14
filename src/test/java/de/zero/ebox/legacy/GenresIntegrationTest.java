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

/** {@code GET js-api/mischungxl/genres} gegen den Seed: 40 Genres (vid 2), 4 Tags (vid 11). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(SeededLegacyDatabaseTestConfiguration.class)
class GenresIntegrationTest {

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
	void genresVorTagsMitHierarchie() {
		List<Map<String, Object>> begriffe = client.get().uri("/js-api/mischungxl/genres?token=devtokennutzer").retrieve()
				.toEntity(new ParameterizedTypeReference<List<Map<String, Object>>>() {
				}).getBody();
		assertThat(begriffe).hasSize(44);
		assertThat(begriffe.subList(0, 40)).allSatisfy(b -> assertThat(b).containsEntry("vocabulary", "genre").containsEntry("vid", 2));
		assertThat(begriffe.subList(40, 44)).allSatisfy(b -> assertThat(b).containsEntry("vocabulary", "tag").containsEntry("vid", 11));
		assertThat(begriffe).filteredOn(b -> b.get("tid").equals(123)).singleElement()
				.satisfies(b -> assertThat(b).containsEntry("name", "deep house").containsEntry("parent", 20));
		assertThat(begriffe).filteredOn(b -> b.get("tid").equals(20)).singleElement()
				.satisfies(b -> assertThat(b).containsEntry("parent", 0));
	}

	@Test
	void anonymOhneRecht() {
		assertThat(client.get().uri("/js-api/mischungxl/genres.json").retrieve().toBodilessEntity().getStatusCode().value())
				.isEqualTo(403);
	}
}
