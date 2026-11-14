package de.zero.ebox.user;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;

import de.zero.ebox.FakeKeycloak;
import de.zero.ebox.SeededLegacyDatabaseTestConfiguration;

/** E5/02: Keycloak-JWT gilt vor Session und Token; Rollen aus dem Token, Name aus Drupal. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(SeededLegacyDatabaseTestConfiguration.class)
class JwtIntegrationTest {

	static final FakeKeycloak KEYCLOAK = new FakeKeycloak();

	@DynamicPropertySource
	static void keycloak(DynamicPropertyRegistry registry) {
		registry.add("ebox.keycloak.issuer", KEYCLOAK::issuer);
	}

	@LocalServerPort
	int port;

	record Antwort(Integer uid, String name, List<Rolle> rollen, Anmeldeweg anmeldeweg) {
	}

	@Test
	void jwtVorToken() {
		RestClient client = RestClient.builder().baseUrl("http://localhost:" + port).build();
		Antwort antwort = client.get().uri("/ebox/internal/whoami?token=devtokenmadmin")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + KEYCLOAK.token(3, "default-roles-test", "nutzer", "uploader"))
				.retrieve().body(Antwort.class);
		assertThat(antwort.uid()).isEqualTo(3);
		assertThat(antwort.name()).isEqualTo("uploader");
		assertThat(antwort.anmeldeweg()).isEqualTo(Anmeldeweg.JWT);
		assertThat(antwort.rollen()).containsExactlyInAnyOrder(Rolle.NUTZER, Rolle.UPLOADER);
	}
}
