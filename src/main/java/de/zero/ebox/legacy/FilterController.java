package de.zero.ebox.legacy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import de.zero.ebox.artist.ArtistLeser;
import de.zero.ebox.filter.Filterkriterien;
import de.zero.ebox.filter.GespeicherteFilter;
import de.zero.ebox.filter.SetFilter;
import de.zero.ebox.set.SetLesedaten;
import de.zero.ebox.user.AktuellerNutzer;
import de.zero.ebox.user.Rolle;
import tools.jackson.databind.json.JsonMapper;

/** Set-Liste nach Filter, Filter-Abgleich der App und gespeicherte Filter (Vertrag 4.3, 4.6, 4.15). */
@RestController
class FilterController {

	private static final long STANDARD_PERPAGE = 30;

	private final FilterParameterLeser leser;

	private final SetFilter setFilter;

	private final GespeicherteFilter gespeicherte;

	private final ArtistLeser artists;

	private final MxlnodeAbbildung abbildung;

	private final JsonMapper mapper;

	FilterController(FilterParameterLeser leser, SetFilter setFilter, GespeicherteFilter gespeicherte,
			ArtistLeser artists, MxlnodeAbbildung abbildung, JsonMapper mapper) {
		this.leser = leser;
		this.setFilter = setFilter;
		this.gespeicherte = gespeicherte;
		this.artists = artists;
		this.abbildung = abbildung;
		this.mapper = mapper;
	}

	/**
	 * {@code GET js-api/mischungxl} (index): {@code [Mxlnode]} der Seite, sortiert je nach Filter.
	 * {@code perpage} hat kein Maximum (wie Drupal).
	 */
	@GetMapping(path = { "/js-api/mischungxl", "/js-api/mischungxl.json" }, produces = MediaType.APPLICATION_JSON_VALUE)
	List<Map<String, @Nullable Object>> index(LegacyParameter parameter, AktuellerNutzer nutzer) {
		Filterkriterien kriterien = leser.lese(parameter, nutzer);
		SetFilter.Seite seite = seite(parameter.roh("perpage"), parameter.roh("page"));
		if (kriterien == null || seite == null) {
			return List.of();
		}
		List<Integer> nids = setFilter.suche(kriterien, nutzer.uid(), seite);
		Map<Integer, SetLesedaten> daten = abbildung.lade(nids, nutzer);
		return nids.stream().map(nid -> daten.containsKey(nid) ? abbildung.abbilden(daten.get(nid)) : abbildung.leer())
				.toList();
	}

	/**
	 * {@code POST js-api/mischungxl/filtercheck}: nids im Filter, neueste zuerst; Body schränkt auf nids ein
	 * ({@code []} = alle). {@code before} wirkt auch ohne {@code entriesperartist} (in Drupal ungültiges SQL).
	 */
	@PostMapping(path = { "/js-api/mischungxl/filtercheck", "/js-api/mischungxl/filtercheck.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	List<Integer> filtercheck(LegacyParameter parameter, AktuellerNutzer nutzer,
			@RequestBody(required = false) @Nullable String body,
			@RequestHeader(value = HttpHeaders.CONTENT_TYPE, required = false) @Nullable String contentType,
			HttpServletRequest request) {
		Filterkriterien kriterien = leser.lese(parameter, nutzer);
		LegacyBody.NidListe einschraenkung = LegacyBody.nidListe(mapper, body, contentType, request);
		RohSql vor = rohSql(parameter, "before");
		RohSql limit = rohSql(parameter, "limit");
		if (kriterien == null || einschraenkung instanceof LegacyBody.Unbrauchbar || vor.ungueltig() || limit.ungueltig()) {
			return List.of();
		}
		Long limitWert = null;
		if (limit.wert() != null) {
			if (limit.wert().signum() < 0) {
				return List.of();
			}
			limitWert = ganzzahl(limit.wert());
			if (limitWert == null) {
				return List.of();
			}
		}
		List<Integer> nids = einschraenkung instanceof LegacyBody.Nids liste ? liste.nids() : List.of();
		return setFilter.imFilter(kriterien, nutzer.uid(), nids, vor.wert(), limitWert);
	}

	/**
	 * {@code POST js-api/mischungxl/getfilters[?id=]}: Presets und eigene Filter, nach Name sortiert; je
	 * Filter die Parameternamen als Schlüssel ({@code erzeugeRestFilterDto}), {@code djs} als djids.
	 */
	@PostMapping(path = { "/js-api/mischungxl/getfilters", "/js-api/mischungxl/getfilters.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	Map<String, Object> getfilters(LegacyParameter parameter, AktuellerNutzer nutzer) {
		String id = parameter.roh("id");
		Long filterid = id == null && !parameter.vorhanden("id") ? null : Php.alsInt(id);
		List<Map<String, @Nullable Object>> filter = gespeicherte.sichtbare(nutzer.uid(), filterid).stream()
				.map(f -> filterDto(f.filterid(), f.filtername(), f.preset(), f.kriterien())).toList();
		Map<String, Object> antwort = new LinkedHashMap<>();
		antwort.put("filters", filter);
		antwort.put("successful", true);
		return antwort;
	}

	/** {@code erzeugeRestFilterDto}: Parameternamen als Schlüssel in Drupals Reihenfolge, {@code djs} als djids. */
	private Map<String, @Nullable Object> filterDto(@Nullable Integer filterid, @Nullable String filtername,
			@Nullable Boolean preset, Filterkriterien k) {
		Map<String, @Nullable Object> dto = new LinkedHashMap<>();
		dto.put("s", k.titelsuche());
		dto.put("ns", k.titelAusschluss());
		dto.put("genre", k.genres());
		dto.put("genreexclude", k.genreAusschluss());
		dto.put("not_genre", k.genresNegiert());
		dto.put("djs", k.artistnids() == null ? null : artists.djidsZuArtistnids(k.artistnids()));
		dto.put("uid", k.uploader());
		dto.put("votings", k.basisfilter());
		dto.put("bookmarked", k.gemerkt());
		dto.put("lastheard", k.gehoert());
		dto.put("notheard", k.ungehoert());
		dto.put("notvoted", k.unbewertet());
		dto.put("score", k.score());
		dto.put("myvotes", k.eigeneVotes());
		dto.put("entriesperartist", k.setsProArtist());
		dto.put("filterid", filterid);
		dto.put("filtername", filtername);
		dto.put("is_preset", preset);
		dto.put("ignore_entries_from_artists_voted_last_x_days", k.ohneArtistsBewertetSeitTagen());
		dto.put("ignore_entries_from_artists_listened_last_x_days", k.ohneArtistsGehoertSeitTagen());
		return dto;
	}

	/**
	 * {@code POST js-api/mischungxl/editfilter}: ohne {@code filterid} neuen Filter anlegen, sonst ändern
	 * ({@code FilterDAO::filter_edit}). Parameter wie beim Index; {@code filtername} ist Pflicht. Der gespeicherte
	 * Filter wird geladen und von den Parametern überschrieben. Behoben: nur Admins setzen {@code is_preset};
	 * keine roh verketteten Werte im SQL. Neu (nur ebox-backend, für den Filter-Editor): {@code ersetzen=1}
	 * ersetzt die Kriterien vollständig durch die übergebenen Parameter, damit sich Werte auch entfernen lassen.
	 */
	@PostMapping(path = { "/js-api/mischungxl/editfilter", "/js-api/mischungxl/editfilter.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	Map<String, Object> editfilter(LegacyParameter parameter, AktuellerNutzer nutzer) {
		parameter.pflicht("filtername");
		AnonymVerbotenException.pruefe(nutzer);
		FilterParameterLeser.Gelesen gelesen = leser.leseMitFilter(parameter, nutzer,
				Boolean.TRUE.equals(parameter.wahrheitswert("ersetzen")));
		boolean admin = nutzer.hatRolle(Rolle.ADMIN);
		Map<String, Object> antwort = new LinkedHashMap<>();
		if (gelesen.uploaderUngueltig()) {
			antwort.put("successful", false);
			antwort.put("message", "ungültige uid-Liste");
			return antwort;
		}
		boolean preset = admin && Boolean.TRUE.equals(gelesen.preset());
		Integer filterid;
		if (gelesen.filterid() == null) {
			filterid = gespeicherte.anlegen(nutzer.uid(), gelesen.filtername(), preset, gelesen.kriterien());
		}
		else {
			filterid = gelesen.filterid().intValue();
			if (!gespeicherte.darfAendern(filterid, nutzer.uid(), admin)) {
				antwort.put("successful", false);
				antwort.put("message", "update of Filter " + filterid + " not possible or allowed.");
				return antwort;
			}
			gespeicherte.aendern(filterid, nutzer.uid(), gelesen.filtername(), preset, gelesen.kriterien());
		}
		antwort.put("filter", filterDto(filterid, gelesen.filtername(), admin || gelesen.preset() == null ? gelesen.preset() : Boolean.FALSE,
				gelesen.kriterien()));
		antwort.put("successful", true);
		return antwort;
	}

	/**
	 * {@code POST js-api/mischungxl/deletefilter?filterid=}: eigenen Filter bzw. als Admin ein Preset löschen
	 * ({@code FilterDAO::filter_delete}).
	 */
	@PostMapping(path = { "/js-api/mischungxl/deletefilter", "/js-api/mischungxl/deletefilter.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	Map<String, Object> deletefilter(LegacyParameter parameter, AktuellerNutzer nutzer) {
		AnonymVerbotenException.pruefe(nutzer);
		FilterParameterLeser.Gelesen gelesen = leser.leseMitFilter(parameter, nutzer);
		Map<String, Object> antwort = new LinkedHashMap<>();
		if (gelesen.filterid() == null) {
			antwort.put("successful", false);
			antwort.put("message", "no valid filterid ");
			return antwort;
		}
		int filterid = gelesen.filterid().intValue();
		if (!gespeicherte.darfAendern(filterid, nutzer.uid(), nutzer.hatRolle(Rolle.ADMIN))) {
			antwort.put("successful", false);
			antwort.put("message", "Nicht Authoriziert diesen Filter zu löschen.");
			return antwort;
		}
		gespeicherte.loeschen(filterid);
		antwort.put("successful", true);
		return antwort;
	}

	/**
	 * Seite wie Drupals {@code listsets_search_ohne_pager}: {@code LIMIT $perpage OFFSET ($page * $perpage)},
	 * beide roh verkettet.
	 *
	 * @return {@code null}, wenn PostgreSQL das SQL ablehnt (Drupal liefert dann {@code []})
	 * @throws IllegalArgumentException wo PHP 8 bei der Multiplikation abbricht (nicht numerisch, 500)
	 */
	static SetFilter.@Nullable Seite seite(@Nullable String perpage, @Nullable String page) {
		double faktorPerpage = perpage == null ? STANDARD_PERPAGE : phpZahl(perpage);
		double faktorPage = page == null ? 0 : phpZahl(page);
		BigDecimal limit = perpage == null ? BigDecimal.valueOf(STANDARD_PERPAGE) : Php.alsSqlZahl(perpage);
		if (limit == null || limit.signum() < 0) {
			return null;
		}
		double offset = faktorPage * faktorPerpage;
		if (Double.isNaN(offset) || Double.isInfinite(offset) || offset < 0) {
			return null;
		}
		Long limitWert = ganzzahl(limit);
		Long offsetWert = ganzzahl(BigDecimal.valueOf(offset));
		return limitWert == null || offsetWert == null ? null : new SetFilter.Seite(limitWert, offsetWert);
	}

	/** Operand einer PHP-8-Multiplikation: führender numerischer Anteil, sonst TypeError. */
	private static double phpZahl(String wert) {
		Double zahl = Php.numerischerAnfang(wert);
		if (zahl == null) {
			throw new IllegalArgumentException("Nicht numerischer Operand: " + wert);
		}
		return zahl;
	}

	/** PostgreSQL rundet numerische LIMIT/OFFSET auf bigint; zu groß ist ein Fehler. */
	private static @Nullable Long ganzzahl(BigDecimal wert) {
		try {
			return wert.setScale(0, RoundingMode.HALF_UP).longValueExact();
		}
		catch (ArithmeticException e) {
			return null;
		}
	}

	/** Roh ins SQL verketteter Parameter von filtercheck; {@code ""} und fehlend zählen nicht ({@code != null}). */
	private static RohSql rohSql(LegacyParameter parameter, String name) {
		String wert = parameter.roh(name);
		if (wert == null) {
			// als Array: "Array" im SQL
			return new RohSql(null, parameter.vorhanden(name));
		}
		if (wert.isEmpty()) {
			return new RohSql(null, false);
		}
		BigDecimal zahl = Php.alsSqlZahl(wert);
		return new RohSql(zahl, zahl == null);
	}

	private record RohSql(@Nullable BigDecimal wert, boolean ungueltig) {
	}
}
