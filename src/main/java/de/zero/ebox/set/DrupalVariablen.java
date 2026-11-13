package de.zero.ebox.set;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jooq.DSLContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Liest Drupal-Variablen (Tabelle {@code variable}, PHP-serialisiert), wie {@code variable_get}. */
@Service
public class DrupalVariablen {

	/** Vokabular der Genres ({@code MxlSettings::getMischungxlTaxonomyVidGenres}). */
	public static final String VOKABULAR_GENRES = "mischungxl_tax_vocabulary";

	/** Vokabular der Tags ({@code MxlSettings::getMischungxlTaxonomyVidTags}). */
	public static final String VOKABULAR_TAGS = "mischungxl_artist_tax_vocabulary";

	private static final Pattern SERIALISIERTE_ZAHL = Pattern.compile("^(?:s:\\d+:\"|i:)\\s*([+-]?\\d+)");

	private final DSLContext dsl;

	public DrupalVariablen(DSLContext dsl) {
		this.dsl = dsl;
	}

	/** {@code (int) variable_get(name)}: führende Zahl eines serialisierten Strings oder Ints, sonst 0. */
	@Transactional(readOnly = true)
	public int ganzzahl(String name) {
		return ganzzahl(name, 0);
	}

	/** Wie {@link #ganzzahl(String)}, mit Vorgabe, wenn die Variable fehlt ({@code variable_get(name, standard)}). */
	@Transactional(readOnly = true)
	public int ganzzahl(String name, int standard) {
		String serialisiert = dsl.resultQuery("SELECT value FROM variable WHERE name = ?", name).fetchOne(0, String.class);
		if (serialisiert == null) {
			return standard;
		}
		Matcher zahl = SERIALISIERTE_ZAHL.matcher(serialisiert);
		return zahl.find() ? Integer.parseInt(zahl.group(1)) : 0;
	}
}
