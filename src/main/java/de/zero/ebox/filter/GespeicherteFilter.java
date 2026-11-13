package de.zero.ebox.filter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.jooq.DSLContext;
import org.jooq.Record;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gespeicherte Filter ({@code mischungxl_filter}): {@code Preset-Filter} für alle und eigene Filter
 * eines Nutzers. Lesen wie Drupals {@code FilterDAO::get_list_query}.
 */
@Service
public class GespeicherteFilter {

	private static final String SPALTEN = """
			SELECT filterid, filtername, is_preset, titlesearch, exclude_titlesearch, include_tags, exclude_tags,
			       include_tags_exclude, artistnids, uploaders, mode, bookmarked, lastheard, notheard, notvoted, score,
			       myvotes, entriesperartist, ignore_entries_from_artists_voted_last_x_days,
			       ignore_entries_from_artists_listened_last_x_days
			  FROM mischungxl_filter
			 WHERE (is_preset = TRUE OR uid = ?)
			""";

	private final DSLContext dsl;

	public GespeicherteFilter(DSLContext dsl) {
		this.dsl = dsl;
	}

	/** Für den Nutzer sichtbare Filter (Presets und eigene), nach Name sortiert; optional nur eine filterid. */
	@Transactional(readOnly = true)
	public List<Filter> sichtbare(int uid, @Nullable Long filterid) {
		List<Object> binds = new ArrayList<>(List.of(uid));
		String sql = SPALTEN;
		if (filterid != null) {
			sql += " AND filterid = ?";
			binds.add(filterid);
		}
		return dsl.resultQuery(sql + " ORDER BY filtername", binds.toArray()).fetch(GespeicherteFilter::abbilden);
	}

	/** Ein für den Nutzer sichtbarer Filter; fremde Filter, die kein Preset sind, gibt es für ihn nicht. */
	@Transactional(readOnly = true)
	public Optional<Filter> sichtbarer(int uid, long filterid) {
		return sichtbare(uid, filterid).stream().findFirst();
	}

	private static Filter abbilden(Record r) {
		// Drupal liest Wahrheitswerte als INT und wandelt per filter_var(): NULL wird false
		Filterkriterien kriterien = new Filterkriterien(r.get("titlesearch", String.class),
				r.get("exclude_titlesearch", String.class), liste(r, "include_tags"), wahr(r, "include_tags_exclude"),
				liste(r, "exclude_tags"), artistnids(r), langListe(r, "uploaders"), r.get("mode", Integer.class),
				wahr(r, "bookmarked"), wahr(r, "lastheard"), wahr(r, "notheard"), wahr(r, "notvoted"), wahr(r, "score"),
				liste(r, "myvotes"), r.get("entriesperartist", Integer.class),
				r.get("ignore_entries_from_artists_voted_last_x_days", Integer.class),
				r.get("ignore_entries_from_artists_listened_last_x_days", Integer.class));
		return new Filter(r.get("filterid", Integer.class), r.get("filtername", String.class), wahr(r, "is_preset"),
				kriterien);
	}

	private static boolean wahr(Record r, String spalte) {
		return Boolean.TRUE.equals(r.get(spalte, Boolean.class));
	}

	private static @Nullable List<Integer> liste(Record r, String spalte) {
		Integer[] werte = r.get(spalte, Integer[].class);
		return werte == null ? null : Arrays.asList(werte);
	}

	/** Ein leeres Array in der DB filtert in Drupal nicht (PHP: {@code []} ist falsch), also wie fehlend. */
	private static @Nullable List<Integer> artistnids(Record r) {
		List<Integer> werte = liste(r, "artistnids");
		return werte == null || werte.isEmpty() ? null : werte;
	}

	private static @Nullable List<Long> langListe(Record r, String spalte) {
		List<Integer> werte = liste(r, spalte);
		return werte == null ? null : werte.stream().map(Integer::longValue).toList();
	}

	/**
	 * @param filtername kann in der DB fehlen
	 * @param preset {@code Preset-Filter}
	 */
	public record Filter(int filterid, @Nullable String filtername, boolean preset, Filterkriterien kriterien) {
	}
}
