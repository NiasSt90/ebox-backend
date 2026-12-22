package de.zero.ebox.legacy;

import static de.zero.ebox.db.legacy.Tables.NODE;

import java.time.LocalDate;
import java.time.DateTimeException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.jooq.DSLContext;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.zero.ebox.set.SetHerkunft.Herkunft;
import de.zero.ebox.set.SetSchreiber;
import de.zero.ebox.set.SetSchreiber.NeuesSet;
import de.zero.ebox.set.TrackScan;
import de.zero.ebox.set.UnbekannterArtistException;
import de.zero.ebox.user.AktuellerNutzer;
import de.zero.ebox.user.DrupalProperties;
import de.zero.ebox.user.Rolle;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Der Weg von rssdl (Vertrag 4.17, Umschalt-Schritt S6a): Set anlegen ({@code POST js-api/node}), lesen und
 * veröffentlichen ({@code GET}/{@code PUT js-api/node/{nid}}) und den Track-Scan auslösen
 * ({@code GET node/{nid}?forcemp3info}, eine Drupal-HTML-Seite).
 * <p>
 * Abweichungen (E6-Spec): Anlegen nur als Uploader oder Admin; {@code PUT} übernimmt nur {@code status} statt eines
 * vollen Formular-Speicherns; Lesen unveröffentlichter Sets und der Scan nur für Eigentümer oder Admin (Scan von Import-Sets: jeder Uploader). Gespeichert
 * wird nie mit Löschen der Dateien.
 */
@RestController
class NodeController {

	/** {@code mxltype}-Werte der Importer (Import-Sets, E6/02). */
	static final Set<String> IMPORT_TYPEN = Set.of("rss", "FileImport", "BdmImport", "SoundcloudImport");

	private final SetSchreiber schreiber;

	private final TrackScan scan;

	private final DrupalNodeObjekt nodeObjekt;

	private final DSLContext dsl;

	private final DrupalProperties drupal;

	private final JsonMapper mapper;

	NodeController(SetSchreiber schreiber, TrackScan scan, DrupalNodeObjekt nodeObjekt, DSLContext dsl,
			DrupalProperties drupal, JsonMapper mapper) {
		this.schreiber = schreiber;
		this.scan = scan;
		this.nodeObjekt = nodeObjekt;
		this.dsl = dsl;
		this.drupal = drupal;
		this.mapper = mapper;
	}

	/** {@code POST js-api/node}: Body JSON wie das Drupal-Formular; Antwort {@code {nid, uri}}. */
	@PostMapping(path = { "/js-api/node", "/js-api/node.json" }, produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<Object> anlegen(AktuellerNutzer nutzer, @RequestBody(required = false) @Nullable String body) {
		if (!darfAnlegen(nutzer)) {
			return zugriffVerweigert(nutzer);
		}
		JsonNode n = body == null || body.isBlank() ? mapper.createObjectNode() : mapper.readTree(body);
		// ohne bzw. mit anderem Typ scheitert in Drupal schon node_access('create', $type): 401
		if (!n.isObject() || !"mischungxl".equals(n.path("type").asString(""))) {
			return zugriffVerweigert(nutzer);
		}
		String titel = text(n, "title");
		if (titel.isBlank()) {
			return formFehler("title", "Titel field is required.");
		}
		String mxltype = text(n, "mxltype").isEmpty() ? "Unknown" : text(n, "mxltype");
		List<String> artistnamen = text(n, "artistnames").isBlank() ? List.of()
				: Arrays.stream(text(n, "artistnames").split(",")).map(String::strip).filter(s -> !s.isEmpty()).toList();
		int nid;
		try {
			nid = schreiber.anlegen(new NeuesSet(titel, text(n, "fulltitle"), aufnahmedatum(n.path("setcreatedfield")),
					artistnamen, n.path("artistdetection_disabled").asInt(0) == 1,
					!n.has("taxonomy_by_dj") || n.path("taxonomy_by_dj").asInt(1) == 1, List.of(), mxltype, "",
					nutzer.uid(), n.path("status").asInt(0) == 1 ? 1 : 0,
					IMPORT_TYPEN.contains(mxltype) ? Herkunft.IMPORT : Herkunft.MANUELL));
		}
		catch (UnbekannterArtistException e) {
			return formFehler("artistnames", "Artist " + e.name() + " noch nicht angelegt. Bitte zuerst den Artist anlegen !");
		}
		Map<String, Object> antwort = new LinkedHashMap<>();
		antwort.put("nid", nid);
		antwort.put("uri", drupal.baseUrl() + "/js-api/node/" + nid);
		return ResponseEntity.ok(antwort);
	}

	/** {@code GET js-api/node/{nid}}: das rohe Node-Objekt. */
	@GetMapping(path = { "/js-api/node/{nid:\\d+}", "/js-api/node/{nid:\\d+}.json" }, produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<Object> lesen(@PathVariable int nid, AktuellerNutzer nutzer) {
		Optional<Map<String, @Nullable Object>> node = nodeObjekt.laden(nid);
		if (node.isEmpty()) {
			return nichtGefunden(nid);
		}
		boolean veroeffentlicht = "1".equals(node.get().get("status"));
		if (veroeffentlicht ? nutzer.istAnonym() : !eigentuemerOderAdmin(nutzer, nid)) {
			return zugriffVerweigert(nutzer);
		}
		return ResponseEntity.ok(node.get());
	}

	/** {@code PUT js-api/node/{nid}}: rssdl schickt das ganze Objekt mit {@code status=1}; übernommen wird nur der Status. */
	@PutMapping(path = { "/js-api/node/{nid:\\d+}", "/js-api/node/{nid:\\d+}.json" }, produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<Object> aendern(@PathVariable int nid, AktuellerNutzer nutzer,
			@RequestBody(required = false) @Nullable String body) {
		if (nodeObjekt.laden(nid).isEmpty()) {
			return nichtGefunden(nid);
		}
		if (!eigentuemerOderAdmin(nutzer, nid)) {
			return zugriffVerweigert(nutzer);
		}
		JsonNode n = body == null || body.isBlank() ? mapper.createObjectNode() : mapper.readTree(body);
		if (n.has("status")) {
			schreiber.statusSetzen(nid, n.path("status").asInt(0) == 1 ? 1 : 0);
		}
		Map<String, Object> antwort = new LinkedHashMap<>();
		antwort.put("nid", nid);
		antwort.put("uri", drupal.baseUrl() + "/js-api/node/" + nid);
		return ResponseEntity.ok(antwort);
	}

	/**
	 * {@code GET node/{nid}?forcemp3info}: Track-Scan (rssdl nach dem Herunterladen). nginx leitet nur Aufrufe mit diesem
	 * Parameter hierher; die Drupal-Seite selbst bleibt bei Drupal.
	 * <p>
	 * Wie Drupal ({@code mischungxlnode_theme.php}) wird nur gescannt, wenn der Wert im PHP-Sinn wahr ist oder das Set
	 * noch keine Tracks hat. rssdl schickt den Parameter ohne Wert und wiederholt den Aufruf bei jedem Lauf für alle
	 * bekannten Einträge – so bleibt es beim einen Scan nach dem ersten Herunterladen.
	 */
	@GetMapping(path = "/node/{nid:\\d+}", params = "forcemp3info", produces = MediaType.TEXT_HTML_VALUE)
	ResponseEntity<String> trackScan(@PathVariable int nid, AktuellerNutzer nutzer,
			@RequestParam("forcemp3info") String forcemp3info) {
		Optional<Map<String, @Nullable Object>> node = nodeObjekt.laden(nid);
		if (node.isEmpty()) {
			return ResponseEntity.status(HttpStatus.NOT_FOUND).body(html("Seite nicht gefunden"));
		}
		if (!eigentuemerOderAdmin(nutzer, nid) && !uploaderBeiImportSet(nutzer, node.get())) {
			return ResponseEntity.status(HttpStatus.FORBIDDEN).body(html("Zugriff verweigert"));
		}
		boolean ohneTracks = node.get().get("trackinfo") instanceof List<?> tracks && tracks.isEmpty();
		if (!Php.wahr(forcemp3info) && !ohneTracks) {
			return ResponseEntity.ok(html("Kein Track-Scan (Set hat schon Tracks)"));
		}
		TrackScan.Ergebnis ergebnis = scan.scannen(nid);
		return ResponseEntity.ok(html("Track-Scan: " + ergebnis.tracks() + " Tracks"
				+ (ergebnis.probleme().isEmpty() ? "" : ", " + ergebnis.probleme().size() + " Probleme")));
	}

	private static boolean darfAnlegen(AktuellerNutzer nutzer) {
		return nutzer.rollen().contains(Rolle.UPLOADER) || nutzer.rollen().contains(Rolle.ADMIN);
	}

	/**
	 * Import-Sets (mxltype eines Importers) darf jeder Uploader scannen, egal wem sie gehören: rssdl ruft den Scan für
	 * alle bekannten Einträge auf, auch für alte, die der Import noch unter dem Admin-Konto angelegt hat. Sets echter
	 * Nutzer (manuelle Uploads) bleiben Eigentümer und Admins vorbehalten.
	 */
	private static boolean uploaderBeiImportSet(AktuellerNutzer nutzer, Map<String, @Nullable Object> node) {
		return nutzer.rollen().contains(Rolle.UPLOADER) && node.get("mxltype") instanceof String typ
				&& IMPORT_TYPEN.contains(typ);
	}

	private boolean eigentuemerOderAdmin(AktuellerNutzer nutzer, int nid) {
		if (nutzer.istAnonym()) {
			return false;
		}
		if (nutzer.rollen().contains(Rolle.ADMIN)) {
			return true;
		}
		Integer eigentuemer = dsl.select(NODE.UID).from(NODE).where(NODE.NID.eq(nid)).fetchOne(NODE.UID);
		return eigentuemer != null && eigentuemer == nutzer.uid();
	}

	/** {@code setcreatedfield {year, month, day}} → Datum; ungültig oder fehlend → keins. */
	private static @Nullable LocalDate aufnahmedatum(JsonNode feld) {
		if (!feld.isObject()) {
			return null;
		}
		try {
			return LocalDate.of(feld.path("year").asInt(), feld.path("month").asInt(), feld.path("day").asInt());
		}
		catch (DateTimeException e) {
			return null;
		}
	}

	private static String text(JsonNode n, String feld) {
		JsonNode wert = n.path(feld);
		return wert.isString() || wert.isNumber() ? wert.asString() : "";
	}

	private static ResponseEntity<Object> formFehler(String feld, String meldung) {
		return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE).body(Map.of("form_errors", Map.of(feld, meldung)));
	}

	private static ResponseEntity<Object> nichtGefunden(int nid) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(List.of("Node " + nid + " not found"));
	}

	private static ResponseEntity<Object> zugriffVerweigert(AktuellerNutzer nutzer) {
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
				.body(List.of("Access denied for user " + (nutzer.istAnonym() ? "anonymous" : nutzer.name())));
	}

	private static String html(String text) {
		return "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><title>" + text + "</title></head><body><p>" + text
				+ "</p></body></html>";
	}
}
