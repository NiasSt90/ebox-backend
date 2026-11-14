package de.zero.ebox.user;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import de.zero.ebox.SeededLegacyDatabaseTestConfiguration;

/** Ohne {@code ebox.keycloak.issuer}: Bearer wird ignoriert, der Login antwortet mit 503. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(SeededLegacyDatabaseTestConfiguration.class)
class OhneKeycloakIntegrationTest {

	@LocalServerPort
	int port;

	@Test
	void bearerIgnoriertLogin503() {
		RestClient client = RestClient.builder().baseUrl("http://localhost:" + port)
				.defaultStatusHandler(status -> true, (request, response) -> {
				})
				.build();
		String anmeldeweg = client.get().uri("/ebox/internal/whoami?token=devtokennutzer")
				.header(HttpHeaders.AUTHORIZATION, "Bearer irgendwas").retrieve().body(String.class);
		assertThat(anmeldeweg).contains("\"TOKEN\"");
		assertThat(client.post().uri("/js-api/user/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.body("username=nutzer&password=x").retrieve().toBodilessEntity().getStatusCode().value()).isEqualTo(503);
	}
}
