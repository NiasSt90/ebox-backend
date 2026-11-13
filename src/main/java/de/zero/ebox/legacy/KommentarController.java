package de.zero.ebox.legacy;

import java.util.LinkedHashMap;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import de.zero.ebox.comment.Kommentare;
import de.zero.ebox.set.DrupalVariablen;
import de.zero.ebox.user.AktuellerNutzer;
import de.zero.ebox.user.DrupalProperties;
import de.zero.ebox.user.DrupalRechte;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code POST js-api/comment} (Vertrag 4.16): Kommentar anlegen wie Services {@code _comment_resource_create}
 * mit {@code comment_form}. Autor ist immer der Aufrufer (Drupal übernimmt {@code uid}, {@code name} und
 * {@code timestamp} aus dem Body nicht). Behoben: {@code node.changed} wird gesetzt, die Antwort nennt den eigenen
 * Kommentar, keine IP-Adresse in {@code hostname}.
 */
@RestController
class KommentarController {

	/** {@code '#maxlength' => 64} des Betreff-Felds. */
	private static final int BETREFF_MAX = 64;

	/** {@code truncate_utf8(…, 29, TRUE)} beim abgeleiteten Betreff. */
	private static final int BETREFF_ABGELEITET = 29;

	private final Kommentare kommentare;

	private final DrupalRechte rechte;

	private final DrupalVariablen variablen;

	private final DrupalProperties drupal;

	private final JsonMapper mapper;

	KommentarController(Kommentare kommentare, DrupalRechte rechte, DrupalVariablen variablen, DrupalProperties drupal,
			JsonMapper mapper) {
		this.kommentare = kommentare;
		this.rechte = rechte;
		this.variablen = variablen;
		this.drupal = drupal;
		this.mapper = mapper;
	}

	@PostMapping(path = { "/js-api/comment", "/js-api/comment.json" }, produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<Map<String, Object>> anlegen(AktuellerNutzer nutzer, @RequestBody(required = false) @Nullable String body) {
		if (nutzer.istAnonym() || !rechte.hat(nutzer.uid(), "post comments")) {
			// Services: Zugriff verweigert (anonym schon bei Drupal, kein Recht "post comments")
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
		}
		JsonNode kommentar = kommentar(body);
		String nidText = text(kommentar, "nid");
		if (nidText == null || nidText.isEmpty() || nidText.equals("0")) {
			// services_error('A nid must be provided')
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
		}
		int nid = (int) Php.alsInt(nidText);
		Boolean offen = kommentare.offen(nid);
		String text = text(kommentar, "comment");
		String betreff = text(kommentar, "subject");
		if (offen == null || text == null || text.isBlank()) {
			return formularfehler("comment", "Kommentar ist ein Pflichtfeld.");
		}
		if (betreff != null && betreff.codePointCount(0, betreff.length()) > BETREFF_MAX) {
			return formularfehler("subject", "Betreff darf maximal 64 Zeichen haben.");
		}
		if (!offen && !rechte.hat(nutzer.uid(), "administer comments")) {
			return formularfehler("comment", "Die Diskussion ist geschlossen.");
		}
		int pid = (int) Php.alsInt(text(kommentar, "pid"));
		int format = variablen.ganzzahl("filter_default_format", 1);
		int status = rechte.hat(nutzer.uid(), "post comments without approval") ? Kommentare.VEROEFFENTLICHT
				: Kommentare.NICHT_VEROEFFENTLICHT;
		long jetzt = System.currentTimeMillis() / 1000;
		int cid = kommentare.anlegen(nid, pid, nutzer.uid(), nutzer.name(),
				betreff == null || betreff.isBlank() ? abgeleiteterBetreff(text) : betreff, text, format, status, jetzt);
		Map<String, Object> antwort = new LinkedHashMap<>();
		antwort.put("cid", cid);
		antwort.put("uri", drupal.baseUrl() + "/js-api/comment/" + cid);
		return ResponseEntity.ok(antwort);
	}

	/** Body als JSON-Objekt; {@code {"comment": {…}}} wird ausgepackt ({@code _services_arg_value}). */
	private JsonNode kommentar(@Nullable String body) {
		if (body == null || body.isBlank()) {
			return mapper.createObjectNode();
		}
		try {
			JsonNode wurzel = mapper.readTree(body);
			if (wurzel.isObject() && wurzel.size() == 1 && wurzel.path("comment").isObject()) {
				return wurzel.get("comment");
			}
			return wurzel.isObject() ? wurzel : mapper.createObjectNode();
		}
		catch (JacksonException e) {
			return mapper.createObjectNode();
		}
	}

	private static @Nullable String text(JsonNode objekt, String feld) {
		JsonNode wert = objekt.get(feld);
		return wert == null || wert.isNull() || wert.isContainer() ? null : wert.asString();
	}

	/**
	 * {@code _comment_form_submit}: Text ohne Tags, Entities dekodiert, getrimmt, wortweise auf 29 Zeichen gekürzt;
	 * bleibt nichts übrig, {@code (No subject)}.
	 */
	static String abgeleiteterBetreff(String text) {
		String rein = HtmlUtils.htmlUnescape(text.replaceAll("<[^>]*>", "")).strip();
		if (rein.codePointCount(0, rein.length()) > BETREFF_ABGELEITET) {
			String kopf = rein.substring(0, rein.offsetByCodePoints(0, BETREFF_ABGELEITET + 1));
			int leerzeichen = kopf.lastIndexOf(' ');
			rein = leerzeichen > 0 ? kopf.substring(0, leerzeichen) : kopf.substring(0, rein.offsetByCodePoints(0, BETREFF_ABGELEITET));
		}
		return rein.isEmpty() ? "(No subject)" : rein;
	}

	private static ResponseEntity<Map<String, Object>> formularfehler(String feld, String meldung) {
		return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE).body(Map.of("form_errors", Map.of(feld, meldung)));
	}
}
