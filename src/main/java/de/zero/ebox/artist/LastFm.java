package de.zero.ebox.artist;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import de.zero.ebox.node.PhpText;
import tools.jackson.databind.JsonNode;

/**
 * Zugriff auf Last.fm ({@code artist.getinfo}) – über https, API-Key aus der Konfiguration (Drupal: http, Key im Code).
 */
@Component
@EnableConfigurationProperties(LastFmProperties.class)
public class LastFm {

	/** Ergebnis der Prüfung, ob es einen Artist auf Last.fm gibt. */
	public enum Pruefung {
		GEFUNDEN, NICHT_GEFUNDEN,
		/** Zeitüberschreitung, Netzfehler, Last.fm-Störung oder Limit: später noch einmal versuchen */
		NICHT_ERREICHBAR
	}

	/** Last.fm-Fehlercodes, die „gibt es nicht“ bedeuten (6 = Artist nicht gefunden); alle anderen sind Störungen. */
	private static final int NICHT_GEFUNDEN = 6;

	/** Fehlercodes für dauerhaft verweigerten Zugang: 10 Key ungültig, 26 Key gesperrt, 33 Pro-Abo nötig (seit 12/2026). */
	private static final Set<Integer> GESPERRT = Set.of(10, 26, 33);

	/** Höchstens so oft die Warnung zum gesperrten Zugang. */
	private static final Duration GESPERRT_MELDEN_ALLE = Duration.ofHours(1);

	private static final Logger log = LoggerFactory.getLogger(LastFm.class);

	private final LastFmProperties properties;

	private final RestClient client;

	private final AtomicBoolean ohneKeyGemeldet = new AtomicBoolean();

	private final AtomicReference<Instant> gesperrtGemeldet = new AtomicReference<>(Instant.EPOCH);

	public LastFm(LastFmProperties properties) {
		this.properties = properties;
		JdkClientHttpRequestFactory zeitlimits = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(properties.zeitlimit()).build());
		zeitlimits.setReadTimeout(properties.zeitlimit());
		this.client = RestClient.builder().requestFactory(zeitlimits).build();
	}

	/**
	 * Wie Drupals {@code LastFmArtistFetcher::existOnLastFM()}: Last.fm kennt den Namen, die Antwort hat Bild, Bio oder
	 * ähnliche Artists, und der gefundene Name ist dem gesuchten zu mehr als 70 % ähnlich ({@code similar_text}).
	 */
	public Pruefung gibtEs(String name) {
		if (properties.apiKey().isBlank()) {
			if (ohneKeyGemeldet.compareAndSet(false, true)) {
				log.info("Kein Last.fm-API-Key (EBOX_LASTFM_API_KEY): neue Artists werden nicht über Last.fm erkannt");
			}
			return Pruefung.NICHT_GEFUNDEN;
		}
		Optional<JsonNode> info;
		try {
			info = artistInfo(name);
		}
		catch (LastFmNichtErreichbarException e) {
			log.warn("Last.fm nicht erreichbar: {}", e.getMessage());
			return Pruefung.NICHT_ERREICHBAR;
		}
		catch (LastFmGesperrtException e) {
			// wie ohne Key: sonst bliebe die Aufbereitung des Sets für immer offen
			return Pruefung.NICHT_GEFUNDEN;
		}
		if (info.isEmpty() || !brauchbar(info.get())) {
			return Pruefung.NICHT_GEFUNDEN;
		}
		String gefunden = info.get().path("name").asString("");
		return aehnlichkeitProzent(PhpText.klein(gefunden), PhpText.klein(name)) > 70 ? Pruefung.GEFUNDEN : Pruefung.NICHT_GEFUNDEN;
	}

	/**
	 * {@code artist.getinfo} mit Autokorrektur.
	 *
	 * @return das Objekt {@code artist}, leer wenn Last.fm den Artist nicht kennt
	 * @throws LastFmNichtErreichbarException bei Störung
	 */
	public Optional<JsonNode> artistInfo(String name) {
		URI uri = UriComponentsBuilder.fromUriString(properties.url()).queryParam("method", "artist.getinfo")
				.queryParam("artist", name).queryParam("api_key", properties.apiKey()).queryParam("format", "json")
				.queryParam("autocorrect", "1").encode().build().toUri();
		JsonNode antwort;
		try {
			antwort = client.get().uri(uri).exchange((request, response) -> {
				if (response.getStatusCode().is5xxServerError()) {
					throw new LastFmNichtErreichbarException("HTTP " + response.getStatusCode().value());
				}
				return response.bodyTo(JsonNode.class);
			});
		}
		catch (RestClientException e) {
			throw new LastFmNichtErreichbarException(e.getClass().getSimpleName(), e);
		}
		if (antwort == null) {
			throw new LastFmNichtErreichbarException("leere Antwort");
		}
		if (antwort.has("error")) {
			if (antwort.path("error").asInt() == NICHT_GEFUNDEN) {
				return Optional.empty();
			}
			throw fehler("artist.getinfo", antwort);
		}
		JsonNode artist = antwort.path("artist");
		return artist.isObject() ? Optional.of(artist) : Optional.empty();
	}

	/**
	 * {@code artist.getsimilar}.
	 *
	 * @return die Liste {@code similarartists.artist}
	 * @throws LastFmNichtErreichbarException bei Störung oder wenn die Antwort keine Liste enthält
	 */
	public JsonNode aehnliche(String name) {
		URI uri = UriComponentsBuilder.fromUriString(properties.url()).queryParam("method", "artist.getsimilar")
				.queryParam("artist", name).queryParam("api_key", properties.apiKey()).queryParam("format", "json")
				.encode().build().toUri();
		JsonNode antwort;
		try {
			antwort = client.get().uri(uri).exchange((request, response) -> {
				if (response.getStatusCode().is5xxServerError()) {
					throw new LastFmNichtErreichbarException("HTTP " + response.getStatusCode().value());
				}
				return response.bodyTo(JsonNode.class);
			});
		}
		catch (RestClientException e) {
			throw new LastFmNichtErreichbarException(e.getClass().getSimpleName(), e);
		}
		if (antwort != null && antwort.has("error")) {
			throw fehler("artist.getsimilar", antwort);
		}
		JsonNode liste = antwort == null ? null : antwort.path("similarartists").path("artist");
		if (liste == null || !liste.isArray()) {
			throw new LastFmNichtErreichbarException("keine ähnlichen Artists in der Antwort");
		}
		return liste;
	}

	/**
	 * Fehlerantwort von Last.fm: gesperrter Zugang (höchstens stündlich gewarnt) oder Störung.
	 */
	private RuntimeException fehler(String methode, JsonNode antwort) {
		int code = antwort.path("error").asInt();
		String text = antwort.path("message").asString("");
		if (GESPERRT.contains(code)) {
			Instant jetzt = Instant.now();
			Instant zuletzt = gesperrtGemeldet.get();
			if (zuletzt.plus(GESPERRT_MELDEN_ALLE).isBefore(jetzt) && gesperrtGemeldet.compareAndSet(zuletzt, jetzt)) {
				log.warn("Last.fm verweigert den Zugang ({}: Fehler {}, {}) – Artist-Abgleich nur mit Deezer-Bildern, "
						+ "neue Artists werden nicht über Last.fm erkannt", methode, code, text);
			}
			return new LastFmGesperrtException("Fehler " + code);
		}
		return new LastFmNichtErreichbarException(methode + ": Fehler " + code + (text.isEmpty() ? "" : " (" + text + ")"));
	}

	/** Gibt es einen API-Key? Ohne ihn läuft kein Abgleich. */
	public boolean eingerichtet() {
		return !properties.apiKey().isBlank();
	}

	/**
	 * Wie {@code get_lastfmdata}: alle Namen nacheinander; der erste brauchbare Treffer, dessen Name einem der Namen zu
	 * mehr als 70 % ähnlich ist.
	 *
	 * @return Artist-Info, leer wenn keiner passt
	 * @throws LastFmNichtErreichbarException wenn Last.fm gestört ist
	 */
	public Optional<JsonNode> passendeInfo(List<String> namen) {
		LastFmNichtErreichbarException stoerung = null;
		for (String name : namen) {
			try {
				Optional<JsonNode> info = artistInfo(name);
				if (info.isPresent() && brauchbar(info.get())) {
					String gefunden = PhpText.klein(info.get().path("name").asString(""));
					for (String n : namen) {
						if (aehnlichkeitProzent(gefunden, PhpText.klein(n)) > 70) {
							return info;
						}
					}
				}
			}
			catch (LastFmNichtErreichbarException e) {
				stoerung = e;
			}
		}
		if (stoerung != null) {
			throw stoerung;
		}
		return Optional.empty();
	}

	/** {@code validate_lastfm_raw_data}: Bild, Bio oder ähnliche Artists. */
	private static boolean brauchbar(JsonNode artist) {
		for (JsonNode bild : artist.path("image")) {
			if (!bild.path("#text").asString("").isEmpty()) {
				return true;
			}
		}
		if (!artist.path("bio").path("content").asString("").isEmpty()) {
			return true;
		}
		JsonNode aehnliche = artist.path("similar").path("artist");
		return aehnliche.isObject() || (aehnliche.isArray() && !aehnliche.isEmpty());
	}

	/** PHP {@code similar_text(a, b, $prozent)} auf den UTF-8-Bytes. */
	static double aehnlichkeitProzent(String a, String b) {
		byte[] x = a.getBytes(StandardCharsets.UTF_8);
		byte[] y = b.getBytes(StandardCharsets.UTF_8);
		if (x.length + y.length == 0) {
			return 0;
		}
		return gemeinsam(x, 0, x.length, y, 0, y.length) * 2.0 * 100.0 / (x.length + y.length);
	}

	private static int gemeinsam(byte[] x, int vonX, int bisX, byte[] y, int vonY, int bisY) {
		int max = 0;
		int posX = 0;
		int posY = 0;
		for (int p = vonX; p < bisX; p++) {
			for (int q = vonY; q < bisY; q++) {
				int l = 0;
				while (p + l < bisX && q + l < bisY && x[p + l] == y[q + l]) {
					l++;
				}
				if (l > max) {
					max = l;
					posX = p;
					posY = q;
				}
			}
		}
		if (max == 0) {
			return 0;
		}
		int summe = max;
		if (posX > vonX && posY > vonY) {
			summe += gemeinsam(x, vonX, posX, y, vonY, posY);
		}
		if (posX + max < bisX && posY + max < bisY) {
			summe += gemeinsam(x, posX + max, bisX, y, posY + max, bisY);
		}
		return summe;
	}
}
