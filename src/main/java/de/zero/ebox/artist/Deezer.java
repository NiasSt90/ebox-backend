package de.zero.ebox.artist;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import tools.jackson.databind.JsonNode;

/** Deezer-API ohne Key: Artist-Suche, Artist per ID, ähnliche Artists ({@code related}), echtes Bild vorhanden. */
@Component
public class Deezer {

	/** Deezer-Fehlercode „no data“ (z. B. unbekannte Artist-ID); alle anderen gelten als Störung (4 = Quota). */
	private static final int KEINE_DATEN = 800;

	/** Platzhalterbilder von Deezer ({@code ArtistImageFetcher}), MD5. */
	static final Set<String> PLATZHALTER = Set.of("c5de683e94800f46afe55d5c47bb6b3e",
			"e90e22f0f36703ae3a48bf978232938b", "b9bb96540648f9a7093710fb00617985", "26d60350c97980a3535682630e0a2afe",
			"b1f6063d1919b507c05c4eafd5ebcbd8", "069fa49fb8448d7d8355e09a66bd7573", "3f84b83664cefe811c4758165f91ec89",
			"7495541663c374be672ab9f761d858a1",
			// Silhouette unter …/images/artist/d41d8cd98f00b204e9800998ecf8427e/ (2026), 56, 250, 500, 1000 px
			"e28ea963dfb8c8752fc7fe08c7e51a05", "f69dc990972ff865e6f0826dfe321ff6", "786c9a9535eee5d3571cc8170e220d13",
			"3a0adf20e5abdafa2c1f954ca4537f36");

	/** Kennung, unter der Deezer kein Bild ablegt (MD5 des leeren Textes); fehlende Bilder leiten dorthin weiter. */
	private static final String OHNE_BILD = "/d41d8cd98f00b204e9800998ecf8427e/";

	/** Bild-URL mit Kennung, z. B. {@code …/images/artist/<hash>/56x56-….jpg}; ohne Bild ist {@code <hash>} leer. */
	private static final Pattern BILD_URL = Pattern.compile("^https?://.*/images/artist/[^/]+/[^/]+$");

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

	private final HttpClient bilder;

	public Deezer(ArtistQuellenProperties properties) {
		this.properties = properties;
		JdkClientHttpRequestFactory zeitlimits = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(properties.zeitlimit()).build());
		zeitlimits.setReadTimeout(properties.zeitlimit());
		this.client = RestClient.builder().requestFactory(zeitlimits).build();
		this.bilder = HttpClient.newBuilder().connectTimeout(properties.zeitlimit())
				.followRedirects(HttpClient.Redirect.NORMAL).build();
	}

	/** Leer oder ein Platzhalter von Deezer. */
	static boolean istPlatzhalter(byte[] bild) {
		if (bild.length == 0) {
			return true;
		}
		try {
			return PLATZHALTER.contains(HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(bild)));
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/**
	 * Hat der Artist bei Deezer ein echtes Bild? Lädt {@code picture_small} (56×56); Deezer liefert statt eines fehlenden
	 * Bildes einen Platzhalter (oft per Weiterleitung) oder nichts.
	 *
	 * @throws QuelleNichtErreichbarException wenn das Bild nicht geladen werden kann
	 */
	public boolean hatBild(Artist artist) {
		String url = artist.roh().path("picture_small").asString("");
		if (!BILD_URL.matcher(url).matches() || url.contains(OHNE_BILD)) {
			return false;
		}
		HttpRequest anfrage = HttpRequest.newBuilder(URI.create(url)).timeout(properties.zeitlimit()).GET().build();
		try {
			HttpResponse<InputStream> antwort = bilder.send(anfrage, HttpResponse.BodyHandlers.ofInputStream());
			try (InputStream in = antwort.body()) {
				if (antwort.statusCode() == 404 || antwort.uri().getPath().contains(OHNE_BILD)) {
					return false;
				}
				if (antwort.statusCode() != 200) {
					throw new QuelleNichtErreichbarException("Deezer-Bild: HTTP " + antwort.statusCode());
				}
				return !istPlatzhalter(in.readNBytes(1024 * 1024));
			}
		}
		catch (IOException e) {
			throw new QuelleNichtErreichbarException("Deezer-Bild: " + e.getClass().getSimpleName(), e);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new QuelleNichtErreichbarException("Deezer-Bild: unterbrochen", e);
		}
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
