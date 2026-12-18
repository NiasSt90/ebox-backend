package de.zero.ebox.artist;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import de.zero.ebox.node.PhpText;
import tools.jackson.databind.JsonNode;

/**
 * MusicBrainz ({@code /ws/2}, JSON): MBID zu einem Namen und Genres eines Artists. Höchstens eine Anfrage je
 * {@code musicbrainz-abstand} (deren Regel: 1/s je IP), mit User-Agent.
 */
@Component
public class MusicBrainz {

	private final ArtistQuellenProperties properties;

	private final RestClient client;

	/** ms (nanoTime-basiert); Anfangswert weit in der Vergangenheit, damit die erste Anfrage nicht wartet */
	private long letzteAnfrage = Long.MIN_VALUE / 2;

	public MusicBrainz(ArtistQuellenProperties properties) {
		this.properties = properties;
		JdkClientHttpRequestFactory zeitlimits = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(properties.zeitlimit()).build());
		zeitlimits.setReadTimeout(properties.zeitlimit());
		this.client = RestClient.builder().requestFactory(zeitlimits)
				.defaultHeader("User-Agent", properties.userAgent()).defaultHeader("Accept", "application/json").build();
	}

	/** MBID des Artists mit genau diesem Namen (ohne Groß/Klein) und Suchscore 100; leer, wenn keiner eindeutig passt. */
	public Optional<String> mbid(String name) {
		String lucene = "artist:\"" + name.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
		JsonNode antwort = holen(UriComponentsBuilder.fromUriString(properties.musicbrainzUrl()).path("/ws/2/artist/")
				.queryParam("query", lucene).queryParam("limit", 5).queryParam("fmt", "json").encode().build().toUri());
		List<String> passend = new ArrayList<>();
		for (JsonNode a : antwort.path("artists")) {
			if (a.path("score").asInt(0) == 100 && PhpText.klein(a.path("name").asString("")).equals(PhpText.klein(name))) {
				passend.add(a.path("id").asString(""));
			}
		}
		return passend.size() == 1 && !passend.getFirst().isBlank() ? Optional.of(passend.getFirst()) : Optional.empty();
	}

	/** Genre-Namen des Artists, häufigste zuerst. */
	public List<String> genres(String mbid) {
		JsonNode antwort = holen(UriComponentsBuilder.fromUriString(properties.musicbrainzUrl()).path("/ws/2/artist/{mbid}")
				.queryParam("inc", "genres").queryParam("fmt", "json").build(mbid));
		List<JsonNode> genres = new ArrayList<>();
		antwort.path("genres").forEach(genres::add);
		genres.sort((a, b) -> Integer.compare(b.path("count").asInt(0), a.path("count").asInt(0)));
		return genres.stream().map(g -> g.path("name").asString("")).filter(n -> !n.isBlank()).toList();
	}

	private JsonNode holen(URI uri) {
		warten();
		JsonNode antwort;
		try {
			antwort = client.get().uri(uri).exchange((request, response) -> {
				if (!response.getStatusCode().is2xxSuccessful()) {
					throw new QuelleNichtErreichbarException("MusicBrainz: HTTP " + response.getStatusCode().value());
				}
				return response.bodyTo(JsonNode.class);
			});
		}
		catch (RestClientException e) {
			throw new QuelleNichtErreichbarException("MusicBrainz: " + e.getClass().getSimpleName(), e);
		}
		if (antwort == null) {
			throw new QuelleNichtErreichbarException("MusicBrainz: leere Antwort");
		}
		return antwort;
	}

	private synchronized void warten() {
		long abstand = properties.musicbrainzAbstand().toMillis();
		long jetzt = System.nanoTime() / 1_000_000;
		long bis = letzteAnfrage + abstand;
		if (jetzt < bis) {
			try {
				Thread.sleep(Duration.ofMillis(bis - jetzt));
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new QuelleNichtErreichbarException("MusicBrainz: unterbrochen", e);
			}
		}
		letzteAnfrage = System.nanoTime() / 1_000_000;
	}
}
