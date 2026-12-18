package de.zero.ebox.artist;

import java.net.URI;
import java.net.http.HttpClient;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import tools.jackson.databind.JsonNode;

/** Deezer-API ohne Key: Artist-Suche, Artist per ID, ähnliche Artists ({@code related}). */
@Component
public class Deezer {

	/** Deezer-Fehlercode „no data“ (z. B. unbekannte Artist-ID); alle anderen gelten als Störung (4 = Quota). */
	private static final int KEINE_DATEN = 800;

	/**
	 * @param id Deezer-ID
	 * @param name Schreibweise bei Deezer
	 * @param fans {@code nb_fan}
	 * @param roh das ganze Objekt (Bild-URLs {@code picture_*})
	 */
	public record Artist(long id, String name, long fans, JsonNode roh) {
	}

	private final ArtistQuellenProperties properties;

	private final RestClient client;

	public Deezer(ArtistQuellenProperties properties) {
		this.properties = properties;
		JdkClientHttpRequestFactory zeitlimits = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(properties.zeitlimit()).build());
		zeitlimits.setReadTimeout(properties.zeitlimit());
		this.client = RestClient.builder().requestFactory(zeitlimits).build();
	}

	/** {@code /search/artist}: die ersten {@code limit} Treffer in Deezers Reihenfolge. */
	public List<Artist> suche(String name, int limit) {
		return liste(holen(UriComponentsBuilder.fromUriString(properties.deezerUrl()).path("/search/artist")
				.queryParam("q", name).queryParam("limit", limit).encode().build().toUri()).orElse(null));
	}

	/** {@code /artist/{id}}; leer, wenn es die ID nicht (mehr) gibt. */
	public Optional<Artist> artist(long id) {
		return holen(UriComponentsBuilder.fromUriString(properties.deezerUrl()).path("/artist/{id}").build(id))
				.filter(a -> a.path("id").asLong(0) > 0).map(Deezer::artist);
	}

	/** {@code /artist/{id}/related}: ähnliche Artists, ähnlichste zuerst; leer, wenn es die ID nicht gibt. */
	public List<Artist> verwandte(long id) {
		return liste(holen(UriComponentsBuilder.fromUriString(properties.deezerUrl()).path("/artist/{id}/related")
				.queryParam("limit", 20).build(id)).orElse(null));
	}

	private static List<Artist> liste(JsonNode antwort) {
		List<Artist> artists = new ArrayList<>();
		if (antwort != null) {
			for (JsonNode a : antwort.path("data")) {
				if (a.path("id").asLong(0) > 0 && !a.path("name").asString("").isBlank()) {
					artists.add(artist(a));
				}
			}
		}
		return artists;
	}

	private static Artist artist(JsonNode a) {
		return new Artist(a.path("id").asLong(), a.path("name").asString(""), a.path("nb_fan").asLong(0), a);
	}

	/** @return Antwort; leer bei „no data“ */
	private Optional<JsonNode> holen(URI uri) {
		JsonNode antwort;
		try {
			antwort = client.get().uri(uri).exchange((request, response) -> {
				if (!response.getStatusCode().is2xxSuccessful()) {
					throw new QuelleNichtErreichbarException("Deezer: HTTP " + response.getStatusCode().value());
				}
				return response.bodyTo(JsonNode.class);
			});
		}
		catch (RestClientException e) {
			throw new QuelleNichtErreichbarException("Deezer: " + e.getClass().getSimpleName(), e);
		}
		if (antwort == null) {
			throw new QuelleNichtErreichbarException("Deezer: leere Antwort");
		}
		JsonNode fehler = antwort.path("error");
		if (fehler.isObject()) {
			if (fehler.path("code").asInt() == KEINE_DATEN) {
				return Optional.empty();
			}
			throw new QuelleNichtErreichbarException("Deezer: Fehler " + fehler.path("code").asInt() + " ("
					+ fehler.path("message").asString("") + ")");
		}
		return Optional.of(antwort);
	}
}
