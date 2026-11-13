package de.zero.ebox.legacy;

import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * Parameter eines Legacy-Aufrufs, wie Drupals Services-Server sie den Callbacks übergibt:
 * ausschließlich aus dem Query-String ({@code source: param}), ohne Typumwandlung.
 *
 * <p>In Controllern der Legacy-API als Methodenparameter verfügbar.
 */
public final class LegacyParameter {

	private final PhpQueryString query;

	LegacyParameter(PhpQueryString query) {
		this.query = query;
	}

	/**
	 * Pflichtargument ({@code optional => FALSE}); fehlt es, antwortet Drupal mit 401 und leerem
	 * Body. Ein leerer Wert ({@code ?s=}) gilt als vorhanden.
	 */
	public String pflicht(String name) {
		String wert = query.skalar(name);
		if (wert == null) {
			throw new FehlendesArgumentException(name);
		}
		return wert;
	}

	/** Optionaler Text; {@code null}, wenn er fehlt. */
	public @Nullable String text(String name) {
		return query.skalar(name);
	}

	/** Roh-Wert für eigene Umwandlung mit PHP-Semantik ({@link Php}). */
	@Nullable String roh(String name) {
		return query.skalar(name);
	}

	public boolean vorhanden(String name) {
		return query.vorhanden(name);
	}

	/** {@code (int)}-Umwandlung wie PHP; fehlt der Parameter, gilt {@code standard}. */
	public long ganzzahl(String name, long standard) {
		String wert = query.skalar(name);
		return wert == null ? standard : Php.alsInt(wert);
	}

	/** Boolescher Filterparameter wie {@code FILTER_VALIDATE_BOOLEAN}; {@code null} = nicht gesetzt. */
	public @Nullable Boolean wahrheitswert(String name) {
		return Php.alsBool(query.skalar(name));
	}

	/** Liste ({@code a[]=1&a[]=2} oder {@code a=1}), Elemente per {@code (int)} umgewandelt. */
	public List<Long> ganzzahlListe(String name) {
		return query.liste(name).stream().map(Php::alsInt).toList();
	}

	public List<String> textListe(String name) {
		return query.liste(name);
	}
}
