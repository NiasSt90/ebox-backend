package de.zero.ebox.legacy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import de.zero.ebox.artist.ArtistLeser;
import de.zero.ebox.filter.Filterkriterien;
import de.zero.ebox.filter.GespeicherteFilter;
import de.zero.ebox.user.AktuellerNutzer;

/**
 * Liest Filterparameter der Legacy-API wie Drupals {@code RestFilterParams::getFromArgs}: Werte roh aus
 * dem Query-String (Services wandelt nicht um), dann {@code filter_var} je Typ; ein gespeicherter Filter
 * ({@code filterid}) wird geladen und von explizit gesetzten Parametern überschrieben.
 */
@Component
class FilterParameterLeser {

	/** {@code detect_filter_id_from_titlesearch}: Legacy-Trick {@code s=filterid:<n>}. */
	private static final Pattern FILTERID_IN_SUCHE = Pattern.compile("^filterid:([1-9][0-9]*)$", Pattern.UNIX_LINES);

	private static final Pattern TID = Pattern.compile("[1-9]\\d{0,8}");

	private final GespeicherteFilter gespeicherte;

	private final ArtistLeser artists;

	FilterParameterLeser(GespeicherteFilter gespeicherte, ArtistLeser artists) {
		this.gespeicherte = gespeicherte;
		this.artists = artists;
	}

	/**
	 * @return die wirksamen Kriterien; {@code null}, wenn Drupal aus den Parametern ungültiges SQL baut
	 *         und deshalb nichts findet
	 * @throws IllegalArgumentException wo Drupal mit 500 abbricht: {@code filterid} ungültig, unbekannt
	 *         oder fremd (kein Preset); {@code s}/{@code ns} als Array (PHP-TypeError)
	 */
	@Nullable Filterkriterien lese(LegacyParameter p, AktuellerNutzer nutzer) {
		Gelesen gelesen = leseMitFilter(p, nutzer);
		return gelesen.uploaderUngueltig() ? null : gelesen.kriterien();
	}

	/**
	 * Wie {@link #lese}, dazu {@code filterid}, {@code filtername} und {@code is_preset} – jeweils der
	 * gespeicherte Wert, überschrieben vom expliziten Parameter ({@code RestFilterParams::getFromArgs}).
	 */
	Gelesen leseMitFilter(LegacyParameter p, AktuellerNutzer nutzer) {
		return leseMitFilter(p, nutzer, false);
	}

	/**
	 * @param ersetzen die Kriterien des gespeicherten Filters nicht übernehmen, nur die expliziten Parameter
	 *        (Name und Preset-Flag fallen weiterhin auf den gespeicherten Filter zurück)
	 */
	Gelesen leseMitFilter(LegacyParameter p, AktuellerNutzer nutzer, boolean ersetzen) {
		String suche = text(p, "s");
		Long filterid = Php.alsGueltigeGanzzahl(p.roh("filterid"));
		if (suche != null) {
			Matcher m = FILTERID_IN_SUCHE.matcher(suche);
			if (m.find()) {
				filterid = Long.parseLong(m.group(1));
				suche = "";
			}
		}
		GespeicherteFilter.Filter gespeichert = null;
		if (filterid != null) {
			if (filterid <= 0) {
				throw new IllegalArgumentException("Ungültige filterid " + filterid);
			}
			gespeichert = gespeicherte.sichtbarer(nutzer.uid(), filterid)
					.orElseThrow(() -> new IllegalArgumentException("Filter nicht gefunden oder fremd"));
		}
		Filterkriterien basis = gespeichert == null || ersetzen ? Filterkriterien.KEINE : gespeichert.kriterien();

		List<Long> uploader = null;
		boolean uploaderUngueltig = false;
		if (p.vorhanden("uid")) {
			uploader = ganzzahlenImSql(p.textListe("uid"));
			// Drupal verkettet uid[] roh in ARRAY[…]: ungültiges SQL
			uploaderUngueltig = uploader == null;
		}
		Filterkriterien explizit = new Filterkriterien(suche, text(p, "ns"), genres(p), p.wahrheitswert("not_genre"),
				genreAusschluss(p), artistnids(p), uploader, ganzzahl(p, "votings"), p.wahrheitswert("bookmarked"),
				p.wahrheitswert("lastheard"), p.wahrheitswert("notheard"), p.wahrheitswert("notvoted"),
				p.wahrheitswert("score"), eigeneVotes(p), ganzzahl(p, "entriesperartist"),
				ganzzahl(p, "ignore_entries_from_artists_voted_last_x_days"),
				ganzzahl(p, "ignore_entries_from_artists_listened_last_x_days"));
		String name = p.roh("filtername");
		Boolean preset = p.wahrheitswert("is_preset");
		return new Gelesen(filterid, basis.ueberschriebenVon(explizit),
				name != null ? name : gespeichert == null ? null : gespeichert.filtername(),
				preset != null ? preset : gespeichert == null ? null : Boolean.valueOf(gespeichert.preset()), uploaderUngueltig);
	}

	/**
	 * @param filterid aus {@code filterid} oder {@code s=filterid:<n>}
	 * @param uploaderUngueltig {@code uid[]} hätte in Drupal ungültiges SQL ergeben
	 */
	record Gelesen(@Nullable Long filterid, Filterkriterien kriterien, @Nullable String filtername, @Nullable Boolean preset,
			boolean uploaderUngueltig) {
	}

	private static @Nullable String text(LegacyParameter p, String name) {
		String wert = p.roh(name);
		if (wert == null && p.vorhanden(name)) {
			throw new IllegalArgumentException(name + " als Array (PHP-TypeError in preg_match)");
		}
		return wert;
	}

	private static @Nullable Integer ganzzahl(LegacyParameter p, String name) {
		Long wert = Php.alsGueltigeGanzzahl(p.roh(name));
		return wert == null ? null : (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, wert));
	}

	/** {@code array_intersect} mit den tids der Vokabulare vergleicht Strings: nur kanonische Zahlen treffen. */
	private static @Nullable List<Integer> genres(LegacyParameter p) {
		if (!p.vorhanden("genre")) {
			return null;
		}
		return p.textListe("genre").stream().filter(t -> TID.matcher(t).matches()).map(Integer::valueOf).toList();
	}

	/** {@code array_filter} (ohne {@code ""}/{@code "0"}), dann {@code %d}. */
	private static @Nullable List<Integer> genreAusschluss(LegacyParameter p) {
		if (!p.vorhanden("genreexclude")) {
			return null;
		}
		return p.textListe("genreexclude").stream().filter(t -> !t.isEmpty() && !t.equals("0"))
				.map(t -> (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, Php.alsInt(t)))).toList();
	}

	/**
	 * {@code djs[]} sind Legacy-djids; Drupal setzt sie roh in {@code djid IN (…)} ein. Ungültige Werte
	 * ergeben ungültiges SQL und damit keine artistnids – wie unbekannte djids (dann keine Treffer).
	 */
	private @Nullable List<Integer> artistnids(LegacyParameter p) {
		if (!p.vorhanden("djs")) {
			return null;
		}
		List<Long> djids = ganzzahlenImSql(p.textListe("djs"));
		return djids == null ? List.of() : artists.artistnidsZuDjids(djids);
	}

	/** {@code switch ($mv)} vergleicht lose mit 0–5; alles andere zählt nicht (hier -1). */
	private static @Nullable List<Integer> eigeneVotes(LegacyParameter p) {
		if (!p.vorhanden("myvotes")) {
			return null;
		}
		return p.textListe("myvotes").stream().map(v -> {
			if (!Php.istNumerisch(v)) {
				return -1;
			}
			double zahl = Double.parseDouble(v.strip());
			return zahl == Math.rint(zahl) && zahl >= 0 && zahl <= 5 ? (int) zahl : -1;
		}).toList();
	}

	/**
	 * Werte, die Drupal per {@code implode(',', …)} roh ins SQL setzt, als ganze Zahlen; {@code null}, wenn
	 * PostgreSQL das ablehnen würde. Brüche gelten ebenfalls als ungültig (kein Client sendet sie).
	 */
	static @Nullable List<Long> ganzzahlenImSql(List<String> werte) {
		List<Long> zahlen = new ArrayList<>();
		for (String teil : Arrays.asList(String.join(",", werte).split(",", -1))) {
			BigDecimal zahl = Php.alsSqlZahl(teil);
			if (zahl == null) {
				return null;
			}
			try {
				zahlen.add(zahl.stripTrailingZeros().longValueExact());
			}
			catch (ArithmeticException e) {
				return null;
			}
		}
		return zahlen;
	}
}
