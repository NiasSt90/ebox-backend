package de.zero.ebox.legacy;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import de.zero.ebox.set.SetAenderungen;
import de.zero.ebox.set.SetLesedaten;
import de.zero.ebox.user.AktuellerNutzer;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code POST js-api/mischungxl/getnodes} (Vertrag 4.5): Body ist ein JSON-Array von nids, Antwort
 * {@code [Mxlnode]} nur für aktive Sets, Reihenfolge undefiniert. <b>Leeres Array oder kein Body =
 * alle aktiven Sets</b> (Nachbau-Pflicht; Drupal scheitert daran heute am Speicherlimit).
 */
@RestController
class GetnodesController {

	private final SetAenderungen sets;

	private final MxlnodeAbbildung abbildung;

	private final JsonMapper mapper;

	GetnodesController(SetAenderungen sets, MxlnodeAbbildung abbildung, JsonMapper mapper) {
		this.sets = sets;
		this.abbildung = abbildung;
		this.mapper = mapper;
	}

	@PostMapping(path = { "/js-api/mischungxl/getnodes", "/js-api/mischungxl/getnodes.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	List<Map<String, @Nullable Object>> getnodes(@RequestBody(required = false) @Nullable String body,
			@RequestHeader(value = HttpHeaders.CONTENT_TYPE, required = false) @Nullable String contentType,
			AktuellerNutzer nutzer, HttpServletRequest request) {
		List<Integer> nids = switch (LegacyBody.nidListe(mapper, body, contentType, 
				() -> contentType == null ? PhpQueryString.parse(body) : formularFelder(request))) {
			case LegacyBody.Alle alle -> sets.aktiveSets(List.of());
			case LegacyBody.Nids liste -> sets.aktiveSets(liste.nids());
			case LegacyBody.Unbrauchbar u -> List.of();
		};
		Map<Integer, SetLesedaten> daten = abbildung.lade(nids, nutzer);
		// nicht ladbare Sets (ohne Eigentümer/Revision) liefert Drupal als leeres Mxlnode
		return nids.stream().map(nid -> daten.containsKey(nid) ? abbildung.abbilden(daten.get(nid)) : abbildung.leer())
				.toList();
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
