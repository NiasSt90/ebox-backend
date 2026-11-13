package de.zero.ebox.legacy;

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
		List<Integer> nids = switch (LegacyBody.nidListe(mapper, body, contentType, request)) {
			case LegacyBody.Alle alle -> sets.aktiveSets(List.of());
			case LegacyBody.Nids liste -> sets.aktiveSets(liste.nids());
			case LegacyBody.Unbrauchbar u -> List.of();
		};
		Map<Integer, SetLesedaten> daten = abbildung.lade(nids, nutzer);
		// nicht ladbare Sets (ohne Eigentümer/Revision) liefert Drupal als leeres Mxlnode
		return nids.stream().map(nid -> daten.containsKey(nid) ? abbildung.abbilden(daten.get(nid)) : abbildung.leer())
				.toList();
	}
}
