package de.zero.ebox.legacy;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

import jakarta.servlet.http.HttpServletRequest;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Bodies der Legacy-API ({@code source: data}): Drupal parst JSON nur bei {@code Content-Type:
 * application/json}; ohne Content-Type gilt form-urlencoded.
 */
final class LegacyBody {

	private LegacyBody() {
	}

	/** Ergebnis beim Lesen einer nid-Liste ({@code getnodes}, {@code filtercheck}). */
	sealed interface NidListe permits Alle, Nids, Unbrauchbar {
	}

	/** Leer oder fehlend: keine Einschränkung ({@code [] == NULL} in PHP). */
	record Alle() implements NidListe {
	}

	record Nids(List<Integer> nids) implements NidListe {
	}

	/** Drupal baut daraus ungültiges SQL und liefert eine leere Liste. */
	record Unbrauchbar() implements NidListe {
	}

	/**
	 * Liest eine nid-Liste so, wie Drupals Services-Server den Body parst und {@code getnodes} ihn
	 * verwendet (per Differential-Test ermittelt):
	 * <ul>
	 * <li>leer: keine Einschränkung</li>
	 * <li>JSON: Array → nids; {@code []}, {@code null} und ungültiges JSON → keine Einschränkung;
	 * andere Werte → leere Liste</li>
	 * <li>form-urlencoded (auch ohne {@code Content-Type}): Werte als nids; ohne verwertbare Felder
	 * (auch {@code [1]}) → keine Einschränkung</li>
	 * <li>andere Typen → 406</li>
	 * </ul>
	 *
	 * @throws ResponseStatusException 406 bei nicht unterstütztem Content-Type
	 */
	static NidListe nidListe(JsonMapper mapper, @Nullable String body, @Nullable String contentType,
			Supplier<PhpQueryString> formular) {
		String typ = contentType == null ? "application/x-www-form-urlencoded" : contentType.toLowerCase(Locale.ROOT).strip();
		if (typ.startsWith("application/json")) {
			if (body == null || body.isBlank()) {
				return new Alle();
			}
			JsonNode wurzel;
			try {
				wurzel = mapper.readTree(body);
			}
			catch (JacksonException e) {
				// json_decode() liefert NULL -> keine Einschränkung
				return new Alle();
			}
			if (wurzel == null || wurzel.isNull() || wurzel.isMissingNode()) {
				return new Alle();
			}
			if (!wurzel.isArray()) {
				return new Unbrauchbar();
			}
			if (wurzel.isEmpty()) {
				return new Alle();
			}
			List<String> werte = new ArrayList<>();
			for (JsonNode element : wurzel) {
				werte.add(element.isNumber() || element.isString() ? element.asString() : null);
			}
			return ausWerten(werte);
		}
		if (typ.startsWith("application/x-www-form-urlencoded")) {
			PhpQueryString felder = formular.get();
			List<String> werte = new ArrayList<>();
			for (String name : felder.namen()) {
				// parse_str() verwirft Namen, die mit "[" beginnen
				if (!name.startsWith("[")) {
					werte.add(felder.skalar(name));
				}
			}
			return werte.isEmpty() ? new Alle() : ausWerten(werte);
		}
		throw new ResponseStatusException(HttpStatus.NOT_ACCEPTABLE);
	}

	private static NidListe ausWerten(List<@Nullable String> werte) {
		List<Integer> nids = new ArrayList<>();
		for (String wert : werte) {
			Integer nid = ganzzahl(wert);
			if (nid == null) {
				return new Unbrauchbar();
			}
			nids.add(nid);
		}
		return new Nids(nids);
	}

	/** {@code implode(',', …)} landet als Zahl im SQL: nur ganze Zahlen (auch als String) sind gültig. */
	private static @Nullable Integer ganzzahl(@Nullable String wert) {
		String text = wert == null ? null : wert.strip();
		if (text == null || !text.matches("[+-]?\\d+")) {
			return null;
		}
		try {
			return Integer.valueOf(text);
		}
		catch (NumberFormatException e) {
			return null;
		}
	}

	/** Wie {@link #nidListe(JsonMapper, String, String, Supplier)} mit den Formularfeldern des Requests. */
	static NidListe nidListe(JsonMapper mapper, @Nullable String body, @Nullable String contentType,
			HttpServletRequest request) {
		return nidListe(mapper, body, contentType,
				() -> contentType == null ? PhpQueryString.parse(body) : formularFelder(request));
	}

	/** Formularfelder eines Bodies: ohne Content-Type der rohe Body, sonst die von Tomcat gelesenen Felder. */
	static PhpQueryString formular(@Nullable String body, @Nullable String contentType, HttpServletRequest request) {
		return contentType == null ? PhpQueryString.parse(body) : formularFelder(request);
	}

	/**
	 * Felder eines form-urlencoded Bodies. Tomcat hat den Body schon in die Request-Parameter gelesen
	 * (die Token-Prüfung fragt {@code token} ab); Query-Parameter gehören nicht dazu. Ohne
	 * {@code Content-Type} parst Tomcat nicht, dann gilt der rohe Body.
	 */
	private static PhpQueryString formularFelder(HttpServletRequest request) {
		PhpQueryString query = PhpQueryString.parse(request.getQueryString());
		StringBuilder body = new StringBuilder();
		request.getParameterMap().forEach((name, werte) -> {
			if (!query.vorhanden(name)) {
				for (String wert : werte) {
					body.append(body.isEmpty() ? "" : "&").append(URLEncoder.encode(name, StandardCharsets.UTF_8))
							.append('=').append(URLEncoder.encode(wert, StandardCharsets.UTF_8));
				}
			}
		});
		return PhpQueryString.parse(body.toString());
	}
}
