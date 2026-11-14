package de.zero.ebox.genre;

import static de.zero.ebox.db.legacy.Tables.TERM_DATA;
import static de.zero.ebox.db.legacy.Tables.TERM_HIERARCHY;
import static org.jooq.impl.DSL.coalesce;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.min;

import java.util.List;

import org.jooq.DSLContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import de.zero.ebox.set.DrupalVariablen;

/** Begriffe der Vokabulare Genres und Tags, wie sie Filter ({@code genre[]}, {@code genreexclude[]}) erwarten. */
@Service
public class Genres {

	public enum Vokabular {
		GENRE, TAG
	}

	/** {@code parent} 0 = oberste Ebene; bei mehreren Eltern (Drupal erlaubt das) der kleinste. */
	public record Begriff(int tid, int vid, Vokabular vokabular, String name, int parent, int weight) {
	}

	private final DSLContext dsl;

	private final DrupalVariablen variablen;

	Genres(DSLContext dsl, DrupalVariablen variablen) {
		this.dsl = dsl;
		this.variablen = variablen;
	}

	/** Genres vor Tags, je Vokabular nach Gewicht und Name. */
	@Transactional(readOnly = true)
	public List<Begriff> alle() {
		int genres = variablen.ganzzahl(DrupalVariablen.VOKABULAR_GENRES);
		int tags = variablen.ganzzahl(DrupalVariablen.VOKABULAR_TAGS);
		var parent = coalesce(min(TERM_HIERARCHY.PARENT), inline(0));
		return dsl.select(TERM_DATA.TID, TERM_DATA.VID, TERM_DATA.NAME, TERM_DATA.WEIGHT, parent)
				.from(TERM_DATA)
				.leftJoin(TERM_HIERARCHY).on(TERM_HIERARCHY.TID.eq(TERM_DATA.TID))
				.where(TERM_DATA.VID.in(genres, tags))
				.groupBy(TERM_DATA.TID, TERM_DATA.VID, TERM_DATA.NAME, TERM_DATA.WEIGHT)
				.orderBy(TERM_DATA.VID.eq(genres).desc(), TERM_DATA.WEIGHT, TERM_DATA.NAME, TERM_DATA.TID)
				.fetch(r -> new Begriff(r.value1(), r.value2(), r.value2() == genres ? Vokabular.GENRE : Vokabular.TAG,
						r.value3(), r.value5(), r.value4()));
	}
}
