package de.zero.ebox.legacy;

import static de.zero.ebox.db.legacy.Tables.NODE;

import java.io.IOException;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jooq.DSLContext;
import org.jooq.Record2;
import org.jspecify.annotations.Nullable;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import de.zero.ebox.media.Storage;
import de.zero.ebox.media.Upload;
import de.zero.ebox.set.SetHerkunft;
import de.zero.ebox.set.SetHerkunft.Herkunft;
import de.zero.ebox.set.SetLesedaten;
import de.zero.ebox.set.SetSchreiber;
import de.zero.ebox.set.SetSchreiber.Bearbeitung;
import de.zero.ebox.set.SetSchreiber.NeuesSet;
import de.zero.ebox.set.TrackScan;
import de.zero.ebox.set.UnbekannterArtistException;
import de.zero.ebox.user.AktuellerNutzer;
import de.zero.ebox.user.Rolle;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Set-Pflege (E6/11, Umschalt-Schritt S6b) im Stil der Legacy-API, für Web-Frontend und später Android:
 * <ul>
 * <li>{@code setanlegen}, {@code setbearbeiten}, {@code setstatus}, {@code trackscan}, {@code meinesets},
 * {@code deaktiviertesets} – neu</li>
 * <li>{@code disableset}, {@code forcemp3info} – wie Drupal (Admin, rohes Node-Objekt), aber ohne Dateien zu löschen
 * und ohne volles Neu-Speichern</li>
 * </ul>
 * Rechte: Uploader pflegen eigene Sets ({@code node.uid}) und dürfen sie deaktivieren; Admins alles; Reaktivieren und
 * die Liste der deaktivierten Sets nur Admins. Fehler: 403 ohne Recht, 404 unbekanntes Set, 406 {@code form_errors}.
 */
@RestController
class SetPflegeController {

	/** Höchstzahl je Liste (meinesets, deaktiviertesets). */
	static final int LISTE_MAX = 500;

	private final SetSchreiber schreiber;

	private final SetHerkunft herkunft;

	private final TrackScan scan;

	private final MxlnodeAbbildung abbildung;

	private final DrupalNodeObjekt nodeObjekt;

	private final DSLContext dsl;

	private final JsonMapper mapper;

	private final Upload upload;

	private final Storage storage;

	SetPflegeController(SetSchreiber schreiber, SetHerkunft herkunft, TrackScan scan, MxlnodeAbbildung abbildung,
			DrupalNodeObjekt nodeObjekt, DSLContext dsl, JsonMapper mapper, Upload upload, Storage storage) {
		this.upload = upload;
		this.storage = storage;
		this.schreiber = schreiber;
		this.herkunft = herkunft;
		this.scan = scan;
		this.abbildung = abbildung;
		this.nodeObjekt = nodeObjekt;
		this.dsl = dsl;
		this.mapper = mapper;
	}

	/**
	 * {@code POST js-api/mischungxl/setanlegen}, Body {@code {title, setcreated?: "JJJJ-MM-TT", artistnames?: [],
	 * artistdetection_disabled?, taxonomy_by_dj?, genres?: [tid]}}: neues, unfertiges Set (status 0) zum Hochladen;
	 * Antwort das Set mit dem Ergebnis der Aufbereitung.
	 */
	@PostMapping(path = { "/js-api/mischungxl/setanlegen", "/js-api/mischungxl/setanlegen.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<Object> anlegen(AktuellerNutzer nutzer, @RequestBody(required = false) @Nullable String body) {
		AnonymVerbotenException.pruefe(nutzer);
		if (!uploaderOderAdmin(nutzer)) {
			return verboten();
		}
		JsonNode n = json(body);
		String titel = n.path("title").asString("").strip();
		if (titel.isEmpty()) {
			return formFehler("title", "Titel fehlt");
		}
		try {
			List<Integer> genres = zahlen(n.path("genres"));
			schreiber.pruefeGenres(genres);
			int nid = schreiber.anlegen(new NeuesSet(titel, titel, datum(n.path("setcreated")), texte(n.path("artistnames")),
					n.path("artistdetection_disabled").asBoolean(false), n.path("taxonomy_by_dj").asBoolean(genres.isEmpty()),
					genres, "Webinterface", "", nutzer.uid(), 0, Herkunft.UPLOAD));
			return ResponseEntity.ok(set(nid, nutzer));
		}
		catch (UnbekannterArtistException e) {
			return formFehler("artistnames", "Artist „" + e.name() + "“: " + e.getMessage());
		}
		catch (IllegalArgumentException e) {
			return formFehler("genres", e.getMessage());
		}
	}

	/** {@code POST js-api/mischungxl/setbearbeiten?nid=}, Body wie {@code setanlegen}, fehlende Felder bleiben. */
	@PostMapping(path = { "/js-api/mischungxl/setbearbeiten", "/js-api/mischungxl/setbearbeiten.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<Object> bearbeiten(LegacyParameter parameter, AktuellerNutzer nutzer,
			@RequestBody(required = false) @Nullable String body) {
		int nid = (int) Php.alsInt(parameter.pflicht("nid"));
		AnonymVerbotenException.pruefe(nutzer);
		Optional<ResponseEntity<Object>> fehler = pruefeEigentum(nutzer, nid);
		if (fehler.isPresent()) {
			return fehler.get();
		}
		JsonNode n = json(body);
		if (n.has("title") && n.path("title").asString("").isBlank()) {
			return formFehler("title", "Titel fehlt");
		}
		try {
			schreiber.bearbeiten(nid, new Bearbeitung(n.has("title") ? n.path("title").asString().strip() : null,
					datum(n.path("setcreated")), n.has("artistnames") ? texte(n.path("artistnames")) : null,
					n.has("artistdetection_disabled") ? n.path("artistdetection_disabled").asBoolean() : null,
					n.has("taxonomy_by_dj") ? n.path("taxonomy_by_dj").asBoolean() : null,
					n.has("genres") ? zahlen(n.path("genres")) : null));
			return ResponseEntity.ok(set(nid, nutzer));
		}
		catch (UnbekannterArtistException e) {
			return formFehler("artistnames", "Artist „" + e.name() + "“: " + e.getMessage());
		}
		catch (IllegalArgumentException e) {
			return formFehler("genres", e.getMessage());
		}
	}

	/**
	 * {@code POST js-api/mischungxl/setstatus?nid=&status=0|1}: deaktivieren (Eigentümer, Admin) bzw. reaktivieren
	 * (Admin, nur mit Tracks). Dateien bleiben.
	 */
	@PostMapping(path = { "/js-api/mischungxl/setstatus", "/js-api/mischungxl/setstatus.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<Object> status(LegacyParameter parameter, AktuellerNutzer nutzer) {
		int nid = (int) Php.alsInt(parameter.pflicht("nid"));
		boolean aktiv = Php.alsInt(parameter.pflicht("status")) == 1;
		AnonymVerbotenException.pruefe(nutzer);
		Optional<ResponseEntity<Object>> fehler = pruefeEigentum(nutzer, nid);
		if (fehler.isPresent()) {
			return fehler.get();
		}
		if (aktiv) {
			if (!admin(nutzer)) {
				return verboten();
			}
			if (dsl.fetchCount(dsl.selectFrom("mischungxl_nodes_tracks").where("nid = ?", nid)) == 0) {
				return formFehler("status", "Set hat keine Tracks");
			}
		}
		schreiber.statusSetzen(nid, aktiv ? 1 : 0);
		return ResponseEntity.ok(set(nid, nutzer));
	}

	/**
	 * {@code POST js-api/mischungxl/trackscan?nid=}: Track-Scan (Eigentümer, Admin). Ein unfertiges Set wird mit dem ersten
	 * Track sichtbar (Upload-Dialog). Antwort {@code {tracks, art, probleme, set}}.
	 */
	@PostMapping(path = { "/js-api/mischungxl/trackscan", "/js-api/mischungxl/trackscan.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<Object> trackscan(LegacyParameter parameter, AktuellerNutzer nutzer) {
		int nid = (int) Php.alsInt(parameter.pflicht("nid"));
		AnonymVerbotenException.pruefe(nutzer);
		Optional<ResponseEntity<Object>> fehler = pruefeEigentum(nutzer, nid);
		if (fehler.isPresent()) {
			return fehler.get();
		}
		TrackScan.Ergebnis ergebnis = scan.scannen(nid);
		if (ergebnis.tracks() > 0 && herkunft.unfertig(nid)) {
			schreiber.statusSetzen(nid, 1);
		}
		Map<String, Object> antwort = new LinkedHashMap<>();
		antwort.put("tracks", ergebnis.tracks());
		antwort.put("art", ergebnis.art().name().toLowerCase(java.util.Locale.ROOT));
		antwort.put("probleme", ergebnis.probleme());
		antwort.put("set", set(nid, nutzer));
		return ResponseEntity.ok(antwort);
	}

	/**
	 * {@code POST js-api/mischungxl/upload?nid=&datei=<Dateiname>}, Body = die Datei (roh, z. B.
	 * {@code application/octet-stream}; der Browser zeigt den Fortschritt über {@code xhr.upload}). Eigentümer oder Admin,
	 * höchstens {@code ebox.upload.max-groesse}. Danach {@code trackscan} aufrufen (nach der letzten Datei).
	 * Antwort {@code {datei, groesse}}; 406 bei falscher Endung, 413 zu groß.
	 */
	@PostMapping(path = { "/js-api/mischungxl/upload", "/js-api/mischungxl/upload.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<Object> upload(LegacyParameter parameter, AktuellerNutzer nutzer, HttpServletRequest request)
			throws IOException {
		int nid = (int) Php.alsInt(parameter.pflicht("nid"));
		String datei = parameter.pflicht("datei");
		AnonymVerbotenException.pruefe(nutzer);
		Optional<ResponseEntity<Object>> fehler = pruefeEigentum(nutzer, nid);
		if (fehler.isPresent()) {
			return fehler.get();
		}
		try {
			String name = upload.annehmen(nid, datei, request.getContentLengthLong(), request.getInputStream());
			Map<String, Object> antwort = new LinkedHashMap<>();
			antwort.put("datei", name);
			antwort.put("groesse", java.nio.file.Files.size(storage.verzeichnisZumLesen(Storage.Bereich.SET, nid)
					.orElseThrow().resolve(name)));
			return ResponseEntity.ok(antwort);
		}
		catch (Upload.AbgelehntException e) {
			return e.zuGross() ? ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(Map.of("form_errors", Map.of("datei", e.getMessage())))
					: formFehler("datei", e.getMessage());
		}
	}

	/** {@code GET js-api/mischungxl/meinesets}: eigene Sets aller Status (auch unfertige), neueste zuerst. */
	@GetMapping(path = { "/js-api/mischungxl/meinesets", "/js-api/mischungxl/meinesets.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<Object> meineSets(AktuellerNutzer nutzer) {
		AnonymVerbotenException.pruefe(nutzer);
		if (!uploaderOderAdmin(nutzer)) {
			return verboten();
		}
		return ResponseEntity.ok(sets(dsl.resultQuery("""
				SELECT n.nid FROM node n JOIN mischungxl_nodes mn ON mn.nid = n.nid
				 WHERE n.uid = ? ORDER BY n.created DESC, n.nid DESC LIMIT ?""", nutzer.uid(), LISTE_MAX)
				.fetch(0, Integer.class), nutzer));
	}

	/** {@code GET js-api/mischungxl/deaktiviertesets} (Admin): deaktivierte, nicht unfertige Sets, zuletzt geänderte zuerst. */
	@GetMapping(path = { "/js-api/mischungxl/deaktiviertesets", "/js-api/mischungxl/deaktiviertesets.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<Object> deaktivierteSets(AktuellerNutzer nutzer) {
		AnonymVerbotenException.pruefe(nutzer);
		if (!admin(nutzer)) {
			return verboten();
		}
		return ResponseEntity.ok(sets(dsl.resultQuery("""
				SELECT n.nid FROM node n JOIN mischungxl_nodes mn ON mn.nid = n.nid
				 WHERE n.status = 0
				   AND NOT EXISTS (SELECT 1 FROM ebox.set_herkunft h WHERE h.nid = n.nid AND h.unfertig)
				 ORDER BY n.changed DESC, n.nid DESC LIMIT ?""", LISTE_MAX).fetch(0, Integer.class), nutzer));
	}

	/**
	 * {@code POST js-api/mischungxl/disableset?nid=} (Vertrag 4.14, Android): nur Admin (sonst 401 {@code [null]}),
	 * unbekannte nid {@code [false]}, sonst status 0 und das rohe Node-Objekt. Anders als Drupal bleiben die Dateien.
	 */
	@PostMapping(path = { "/js-api/mischungxl/disableset", "/js-api/mischungxl/disableset.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<Object> disableset(LegacyParameter parameter, AktuellerNutzer nutzer) {
		int nid = (int) Php.alsInt(parameter.pflicht("nid"));
		if (!admin(nutzer)) {
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(new Object[] { null });
		}
		if (!schreiber.statusSetzen(nid, 0)) {
			return ResponseEntity.ok(List.of(false));
		}
		return ResponseEntity.ok(nodeObjekt.laden(nid).orElseThrow());
	}

	/**
	 * {@code POST js-api/mischungxl/forcemp3info?nid=} (Vertrag 3, ohne Client): nur Admin; Track-Scan, Antwort das rohe
	 * Node-Objekt. Drupal speicherte danach das Set neu (und löschte bei status 0 die Dateien) – hier nicht.
	 */
	@PostMapping(path = { "/js-api/mischungxl/forcemp3info", "/js-api/mischungxl/forcemp3info.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<Object> forcemp3info(LegacyParameter parameter, AktuellerNutzer nutzer) {
		int nid = (int) Php.alsInt(parameter.pflicht("nid"));
		if (!admin(nutzer)) {
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(new Object[] { null });
		}
		if (nodeObjekt.laden(nid).isEmpty()) {
			return ResponseEntity.ok(List.of(false));
		}
		scan.scannen(nid);
		return ResponseEntity.ok(nodeObjekt.laden(nid).orElseThrow());
	}

	/** 404 ohne Set, 403 ohne Recht (Admin oder Uploader als Eigentümer). */
	private Optional<ResponseEntity<Object>> pruefeEigentum(AktuellerNutzer nutzer, int nid) {
		Record2<Integer, String> node = dsl.select(NODE.UID, NODE.TYPE).from(NODE).where(NODE.NID.eq(nid)).fetchOne();
		if (node == null || !"mischungxl".equals(node.value2())) {
			return Optional.of(ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Object[] { null }));
		}
		if (admin(nutzer) || (nutzer.rollen().contains(Rolle.UPLOADER) && node.value1() == nutzer.uid())) {
			return Optional.empty();
		}
		return Optional.of(verboten());
	}

	/**
	 * {@code GET js-api/mischungxl/setpflege?nid=} (Eigentümer, Admin): das Set mit dem Block {@code pflege} – der Stand
	 * für den Bearbeiten-Dialog, den {@code Mxlnode} nicht enthält.
	 */
	@GetMapping(path = { "/js-api/mischungxl/setpflege", "/js-api/mischungxl/setpflege.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<Object> pflegezustand(LegacyParameter parameter, AktuellerNutzer nutzer) {
		int nid = (int) Php.alsInt(parameter.pflicht("nid"));
		AnonymVerbotenException.pruefe(nutzer);
		Optional<ResponseEntity<Object>> fehler = pruefeEigentum(nutzer, nid);
		if (fehler.isPresent()) {
			return fehler.get();
		}
		return ResponseEntity.ok(set(nid, nutzer));
	}

	/** {@code Mxlnode} plus {@code pflege} (nur in den Antworten dieser neuen Endpunkte, nicht in getnodes). */
	private Map<String, @Nullable Object> set(int nid, AktuellerNutzer nutzer) {
		List<Map<String, @Nullable Object>> sets = sets(List.of(nid), nutzer);
		return sets.isEmpty() ? abbildung.leer() : sets.getFirst();
	}

	private List<Map<String, @Nullable Object>> sets(List<Integer> nids, AktuellerNutzer nutzer) {
		Map<Integer, SetLesedaten> daten = abbildung.lade(nids, nutzer);
		Map<Integer, Map<String, Object>> pflege = new LinkedHashMap<>();
		if (!nids.isEmpty()) {
			dsl.resultQuery("""
					SELECT mn.nid, n.status, coalesce(h.unfertig, false) AS unfertig, h.herkunft,
					       mn.artistdetection_disabled = 1 AS artistdetection_disabled, mn.taxonomy_by_dj, mn.fulltitle
					  FROM mischungxl_nodes mn JOIN node n ON n.nid = mn.nid
					  LEFT JOIN ebox.set_herkunft h ON h.nid = mn.nid
					 WHERE mn.nid = ANY(?)""", (Object) nids.toArray(Integer[]::new)).forEach(r -> {
				Map<String, Object> p = new LinkedHashMap<>();
				boolean unfertig = Boolean.TRUE.equals(r.get("unfertig", Boolean.class));
				p.put("unfertig", unfertig);
				p.put("deaktiviert", r.get("status", Integer.class) == 0 && !unfertig);
				p.put("herkunft", r.get("herkunft", String.class));
				p.put("artistdetection_disabled", Boolean.TRUE.equals(r.get("artistdetection_disabled", Boolean.class)));
				p.put("taxonomy_by_dj", Boolean.TRUE.equals(r.get("taxonomy_by_dj", Boolean.class)));
				p.put("fulltitle", r.get("fulltitle", String.class));
				pflege.put(r.get("nid", Integer.class), p);
			});
		}
		List<Map<String, @Nullable Object>> sets = new ArrayList<>();
		for (int nid : nids) {
			if (daten.containsKey(nid)) {
				Map<String, @Nullable Object> set = new LinkedHashMap<>(abbildung.abbilden(daten.get(nid)));
				set.put("pflege", pflege.get(nid));
				sets.add(set);
			}
		}
		return sets;
	}

	private static boolean admin(AktuellerNutzer nutzer) {
		return nutzer.rollen().contains(Rolle.ADMIN);
	}

	private static boolean uploaderOderAdmin(AktuellerNutzer nutzer) {
		return admin(nutzer) || nutzer.rollen().contains(Rolle.UPLOADER);
	}

	private JsonNode json(@Nullable String body) {
		return body == null || body.isBlank() ? mapper.createObjectNode() : mapper.readTree(body);
	}

	/** {@code "JJJJ-MM-TT"}; fehlend oder ungültig = keins. */
	private static @Nullable LocalDate datum(JsonNode wert) {
		if (!wert.isString() || wert.asString().isBlank()) {
			return null;
		}
		try {
			return LocalDate.parse(wert.asString().strip());
		}
		catch (DateTimeException e) {
			return null;
		}
	}

	private static List<String> texte(JsonNode liste) {
		List<String> texte = new ArrayList<>();
		for (JsonNode t : liste) {
			if (t.isString() && !t.asString().isBlank()) {
				texte.add(t.asString().strip());
			}
		}
		return texte;
	}

	private static List<Integer> zahlen(JsonNode liste) {
		List<Integer> zahlen = new ArrayList<>();
		for (JsonNode z : liste) {
			if (z.canConvertToInt() || (z.isString() && z.asString().matches("\\d+"))) {
				zahlen.add(z.asInt());
			}
		}
		return zahlen;
	}

	private static ResponseEntity<Object> verboten() {
		return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new Object[] { null });
	}

	private static ResponseEntity<Object> formFehler(String feld, String meldung) {
		return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE).body(Map.of("form_errors", Map.of(feld, meldung)));
	}
}
