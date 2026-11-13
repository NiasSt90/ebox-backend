package de.zero.ebox.legacy;

import java.util.function.LongSupplier;

import org.jspecify.annotations.Nullable;

/**
 * Seitenberechnung wie Drupals {@code pager_query()} (D6, {@code includes/pager.inc}):
 * <ul>
 * <li>Seite aus {@code $_GET['page']} (erstes Element einer Komma-Liste), per {@code (int)}</li>
 * <li>auf {@code 0 … Seitenzahl-1} begrenzt – eine zu große Seite liefert die <b>letzte</b> Seite</li>
 * <li>Offset = Seite × Limit; das Limit geht per {@code (int)} ins SQL</li>
 * </ul>
 *
 * @param offset Zeilen, die übersprungen werden
 * @param limit Zeilen pro Seite; negativ heißt: PostgreSQL lehnt die Abfrage ab, Drupal liefert dann nichts
 */
record DrupalPager(long offset, long limit) {

	/**
	 * @param perpage Roh-Wert des Limits; {@code null} = Standard
	 * @param standardLimit Limit, wenn {@code perpage} fehlt
	 * @param seite Roh-Wert von {@code page}
	 * @param anzahl Gesamtzahl der Treffer (Count-Query), nur bei Bedarf abgefragt
	 * @throws IllegalArgumentException wo PHP 8 abbricht (nicht numerisches Limit)
	 */
	static DrupalPager berechne(@Nullable String perpage, long standardLimit, @Nullable String seite, LongSupplier anzahl) {
		double limit;
		if (perpage == null) {
			limit = standardLimit;
		}
		else {
			Double zahl = Php.numerischerAnfang(perpage);
			if (zahl == null) {
				// PHP 8: TypeError in ceil($anzahl / $limit) -> 500
				throw new IllegalArgumentException("Ungültiges Limit: " + perpage);
			}
			if (zahl == 0) {
				// Drupal (D6 LTS) liefert bei Limit 0 eine leere Liste (per Differential-Test ermittelt)
				return new DrupalPager(0, 0);
			}
			limit = zahl;
		}
		long seitenzahl = (long) Math.ceil(anzahl.getAsLong() / limit);
		String ersteSeite = seite == null ? "" : seite.split(",", -1)[0];
		long gewuenscht = Php.alsInt(ersteSeite);
		long begrenzt = Math.max(0, Math.min(gewuenscht, seitenzahl - 1));
		// db_query_range(): LIMIT (int)$limit OFFSET (int)($seite * $limit)
		return new DrupalPager((long) (begrenzt * limit), (long) limit);
	}

	/** Limit 0 oder negativ: Drupal liefert eine leere Liste. */
	boolean liefertNichts() {
		return limit <= 0;
	}
}
