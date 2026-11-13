package de.zero.ebox.legacy;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import de.zero.ebox.SeededLegacyDatabaseTestConfiguration;

/**
 * {@code GET /mischungxl/download} gegen den Seed: 2001 hat einen Track, 2005 zwei, 2010 sieben.
 * Die Signatur wird so nachgerechnet, wie nginx sie prüft ({@code snippets/media.conf} im Infra-Repo).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "ebox.media.secret=test-secret")
@Import(SeededLegacyDatabaseTestConfiguration.class)
class DownloadIntegrationTest {

	private static final Pattern MEDIA = Pattern.compile("^https://www\\.dj-junkies\\.de/media/([^/]+)/(\\d+)(/.+)/([^/]+)$");

	@LocalServerPort
	int port;

	RestClient client;

	@BeforeEach
	void setUp() {
		client = RestClient.builder().baseUrl("http://localhost:" + port)
				.defaultHeader("X-Forwarded-Host", "www.dj-junkies.de").defaultHeader("X-Forwarded-Proto", "https")
				.defaultStatusHandler(status -> true, (request, response) -> {
				})
				.build();
	}

	@Test
	void einTrackLeitetImmerUm() throws Exception {
		ResponseEntity<String> antwort = download("nid=2001&trackname=egal&token=devtokennutzer");
		assertThat(antwort.getStatusCode()).isEqualTo(HttpStatus.FOUND);
		assertThat(antwort.getHeaders().getFirst("Content-Type")).isEqualTo("audio/mpeg");
		Matcher url = MEDIA.matcher(antwort.getHeaders().getLocation().toString());
		assertThat(url.matches()).isTrue();
		String pfad = URLDecoder.decode(url.group(3), StandardCharsets.UTF_8);
		String name = URLDecoder.decode(url.group(4).replace("+", "%2B"), StandardCharsets.UTF_8);
		assertThat(pfad).isEqualTo("/2001/listen.mp3");
		assertThat(name).isEqualTo("nova kestrel - deep session 041 2026-10-01.mp3");
		assertThat(url.group(4)).as("rawurlencode").contains("%20").doesNotContain("+");
		long ablauf = Long.parseLong(url.group(2));
		assertThat(ablauf - System.currentTimeMillis() / 1000).isBetween(86_000L, 86_400L);
		byte[] md5 = MessageDigest.getInstance("MD5")
				.digest((ablauf + pfad + "/" + name + " test-secret").getBytes(StandardCharsets.UTF_8));
		assertThat(url.group(1)).isEqualTo(Base64.getUrlEncoder().withoutPadding().encodeToString(md5));
	}

	@Test
	void mehrereTracksUeberDenNamen() {
		URI teil2 = download("nid=2005&trackname=quarzwerk - fabrikhalle mix teil 1 und 2 2026-10-05 Part2.mp3&token=devtokennutzer")
				.getHeaders().getLocation();
		assertThat(teil2.toString()).contains("/2005/02%20-%20Fabrikhalle%20Mix%20Teil%202.mp3/");
		ResponseEntity<String> keinTreffer = download("nid=2005&trackname=gibtsnicht.mp3&token=devtokennutzer");
		assertThat(keinTreffer.getStatusCode()).as("Drupal: leere Seite").isEqualTo(HttpStatus.OK);
		ResponseEntity<String> liste = download("nid=2010&token=devtokennutzer");
		assertThat(liste.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(liste.getBody()).contains("01 - low tide.mp3", "02 - driftwood.mp3");
	}

	@Test
	void sonderfaelle() {
		assertThat(download("nid=2001").getStatusCode()).as("anonym").isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(download("nid=2001&token=falsch").getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		ResponseEntity<String> ohneNid = download("token=devtokennutzer");
		assertThat(ohneNid.getStatusCode()).isEqualTo(HttpStatus.FOUND);
		assertThat(ohneNid.getHeaders().getLocation()).hasToString("http://localhost:8080/");
		assertThat(download("nid=999999&trackname=x.mp3&token=devtokennutzer").getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(download("nid=abc&token=devtokennutzer").getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(download("nid=1001&token=devtokennutzer").getStatusCode()).as("Artist-Node ohne Tracks").isEqualTo(HttpStatus.OK);
	}

	private ResponseEntity<String> download(String query) {
		return client.get().uri("/mischungxl/download?" + query).retrieve().toEntity(String.class);
	}
}
