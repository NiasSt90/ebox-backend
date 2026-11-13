package de.zero.ebox.legacy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import de.zero.ebox.bookmark.Bookmarks;
import de.zero.ebox.play.PlayMeldungen;
import de.zero.ebox.set.SetLesedaten;
import de.zero.ebox.user.AktuellerNutzer;
import de.zero.ebox.vote.Votes;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Leichte Schreibzugriffe der Legacy-API (Vertrag 4.11–4.13): Vote, Play-Meldung, Bookmarks. Anonyme
 * Aufrufe werden abgewiesen (403); Drupal schrieb sie unter uid 0.
 */
@RestController
class SchreibController {

	private final Votes votes;

	private final PlayMeldungen plays;

	private final Bookmarks bookmarks;

	private final MxlnodeAbbildung abbildung;

	private final JsonMapper mapper;

	SchreibController(Votes votes, PlayMeldungen plays, Bookmarks bookmarks, MxlnodeAbbildung abbildung, JsonMapper mapper) {
		this.votes = votes;
		this.plays = plays;
		this.bookmarks = bookmarks;
		this.abbildung = abbildung;
		this.mapper = mapper;
	}

	/**
	 * {@code POST js-api/mischungxl/vote?id=&vote=&timestamp=}: {@code vote} fehlt oder ist 0 → eigenen Vote
	 * löschen; 1–5 → abgeben; sonst nichts. Danach {@code node.changed = now}, Antwort das Set.
	 */
	@PostMapping(path = { "/js-api/mischungxl/vote", "/js-api/mischungxl/vote.json" }, produces = MediaType.APPLICATION_JSON_VALUE)
	Map<String, @Nullable Object> vote(LegacyParameter parameter, AktuellerNutzer nutzer) {
		int nid = (int) Php.alsInt(parameter.pflicht("id"));
		AnonymVerbotenException.pruefe(nutzer);
		String vote = parameter.roh("vote");
		long jetzt = jetzt();
		if (Php.gleichNull(vote)) {
			votes.loeschen(nutzer.uid(), nid, jetzt);
		}
		else if (Php.istNumerisch(vote) && gueltig(Double.parseDouble(vote.strip()))) {
			votes.abgeben(nutzer.uid(), nid, (int) Php.alsInt(vote), zeitstempel(parameter, jetzt), jetzt);
		}
		else {
			votes.nurGeaendert(nid, jetzt);
		}
		Map<Integer, SetLesedaten> daten = abbildung.lade(List.of(nid), nutzer);
		return daten.containsKey(nid) ? abbildung.abbilden(daten.get(nid)) : abbildung.leer();
	}

	private static boolean gueltig(double vote) {
		return vote >= Votes.MIN && vote <= Votes.MAX;
	}

	/**
	 * {@code POST js-api/mischungxl/playinform?id=&caller=&timestamp=}: {@code [true]}, für den Superuser
	 * {@code [false]} (zählt nicht).
	 */
	@PostMapping(path = { "/js-api/mischungxl/playinform", "/js-api/mischungxl/playinform.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	List<Boolean> playinform(LegacyParameter parameter, AktuellerNutzer nutzer) {
		int nid = (int) Php.alsInt(parameter.pflicht("id"));
		String caller = parameter.pflicht("caller");
		AnonymVerbotenException.pruefe(nutzer);
		return List.of(plays.melden(nutzer.uid(), nid, caller, zeitstempel(parameter, jetzt())));
	}

	/** {@code POST js-api/mischungxl/addbookmark?timestamp=}: Body nids; Antwort die bearbeiteten Sets. */
	@PostMapping(path = { "/js-api/mischungxl/addbookmark", "/js-api/mischungxl/addbookmark.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	List<Map<String, @Nullable Object>> addbookmark(LegacyParameter parameter, AktuellerNutzer nutzer,
			@RequestBody(required = false) @Nullable String body,
			@RequestHeader(value = HttpHeaders.CONTENT_TYPE, required = false) @Nullable String contentType,
			HttpServletRequest request) {
		AnonymVerbotenException.pruefe(nutzer);
		long zeitstempel = zeitstempel(parameter, jetzt());
		List<Integer> bearbeitet = new ArrayList<>();
		for (int nid : nids(body, contentType, request)) {
			if (bookmarks.hinzufuegen(nutzer.uid(), nid, zeitstempel)) {
				bearbeitet.add(nid);
			}
		}
		return sets(bearbeitet, nutzer);
	}

	/** {@code POST js-api/mischungxl/delbookmark}: Body nids; Antwort die bearbeiteten Sets. */
	@PostMapping(path = { "/js-api/mischungxl/delbookmark", "/js-api/mischungxl/delbookmark.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	List<Map<String, @Nullable Object>> delbookmark(AktuellerNutzer nutzer, @RequestBody(required = false) @Nullable String body,
			@RequestHeader(value = HttpHeaders.CONTENT_TYPE, required = false) @Nullable String contentType,
			HttpServletRequest request) {
		AnonymVerbotenException.pruefe(nutzer);
		long jetzt = jetzt();
		List<Integer> bearbeitet = new ArrayList<>();
		for (int nid : nids(body, contentType, request)) {
			if (bookmarks.entfernen(nutzer.uid(), nid, jetzt)) {
				bearbeitet.add(nid);
			}
		}
		return sets(bearbeitet, nutzer);
	}

	private List<Map<String, @Nullable Object>> sets(List<Integer> nids, AktuellerNutzer nutzer) {
		Map<Integer, SetLesedaten> daten = abbildung.lade(nids, nutzer);
		return nids.stream().map(nid -> daten.containsKey(nid) ? abbildung.abbilden(daten.get(nid)) : abbildung.leer()).toList();
	}

	/**
	 * nids aus dem Body wie Services ({@code source: data}, Typ array) und {@code _services_arg_value}:
	 * JSON-Objekt {@code {"data": …}} wird ausgepackt, ein Skalar wird zur Liste; nicht numerische Werte
	 * findet {@code node_load} nicht.
	 */
	private List<Integer> nids(@Nullable String body, @Nullable String contentType, HttpServletRequest request) {
		List<String> werte = new ArrayList<>();
		String typ = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
		if (typ.startsWith("application/json")) {
			if (body == null || body.isBlank()) {
				return List.of();
			}
			JsonNode wurzel;
			try {
				wurzel = mapper.readTree(body);
			}
			catch (JacksonException e) {
				return List.of();
			}
			if (wurzel.isObject() && wurzel.size() == 1 && wurzel.has("data")) {
				wurzel = wurzel.get("data");
			}
			if (wurzel.isArray() || wurzel.isObject()) {
				wurzel.forEach(e -> werte.add(e.isNumber() || e.isString() ? e.asString() : null));
			}
			else if (wurzel.isNumber() || wurzel.isString()) {
				werte.add(wurzel.asString());
			}
		}
		else {
			LegacyBody.NidListe liste = LegacyBody.nidListe(mapper, body, contentType, request);
			if (liste instanceof LegacyBody.Nids n) {
				return n.nids();
			}
		}
		List<Integer> nids = new ArrayList<>();
		for (String wert : werte) {
			if (wert != null && Php.istNumerisch(wert)) {
				nids.add((int) Php.alsInt(wert));
			}
		}
		return Collections.unmodifiableList(nids);
	}

	/** {@code $timestamp == null ? time() : $timestamp}, dann {@code %d}; {@code ""} zählt als fehlend. */
	private static long zeitstempel(LegacyParameter parameter, long jetzt) {
		String wert = parameter.roh("timestamp");
		return wert == null || wert.isEmpty() ? jetzt : Php.alsInt(wert);
	}

	private static long jetzt() {
		return System.currentTimeMillis() / 1000;
	}
}
