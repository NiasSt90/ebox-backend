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

	/**
	 * Neuen Filter des Nutzers anlegen ({@code FilterDAO::filter_add}): leere Listen werden NULL,
	 * Wahrheitswerte ohne Wert false.
	 *
	 * @return die neue filterid
	 */
	@Transactional
	public int anlegen(int uid, @Nullable String filtername, boolean preset, Filterkriterien k) {
		return dsl.resultQuery("INSERT INTO mischungxl_filter (uid, filtername, is_preset, " + SPALTEN_SCHREIBEN + ") VALUES (?, ?, ?, "
				+ "?, ?, ?::integer[], ?::integer[], ?, ?::integer[], ?::integer[], ?, ?, ?, ?, ?, ?, ?::integer[], ?, ?, ?) RETURNING filterid",
				werte(uid, filtername, preset, k)).fetchOne(0, Integer.class);
	}

	/**
	 * Filter überschreiben ({@code FilterDAO::filter_update}); wie Drupal wird {@code uid} auf den ändernden
	 * Nutzer gesetzt (ein Admin, der ein Preset ändert, wird dessen Eigentümer).
	 */
	@Transactional
	public void aendern(int filterid, int uid, @Nullable String filtername, boolean preset, Filterkriterien k) {
		Object[] werte = werte(uid, filtername, preset, k);
		Object[] mitId = Arrays.copyOf(werte, werte.length + 1);
		mitId[werte.length] = filterid;
		dsl.execute("UPDATE mischungxl_filter SET (uid, filtername, is_preset, " + SPALTEN_SCHREIBEN + ") = (?, ?, ?, "
				+ "?, ?, ?::integer[], ?::integer[], ?, ?::integer[], ?::integer[], ?, ?, ?, ?, ?, ?, ?::integer[], ?, ?, ?) WHERE filterid = ?",
				mitId);
	}

	@Transactional
	public void loeschen(int filterid) {
		dsl.execute("DELETE FROM mischungxl_filter WHERE filterid = ?", filterid);
	}

	/**
	 * Wer einen Filter ändern oder löschen darf ({@code FilterDAO::filter_update_allowed}): Presets nur Admins,
	 * eigene Filter (kein Preset) ihr Eigentümer.
	 */
	@Transactional(readOnly = true)
	public boolean darfAendern(int filterid, int uid, boolean admin) {
		var zeile = dsl.resultQuery("SELECT uid, is_preset FROM mischungxl_filter WHERE filterid = ?", filterid).fetchOne();
		if (zeile == null) {
			return false;
		}
		boolean preset = Boolean.TRUE.equals(zeile.get(1, Boolean.class));
		boolean eigener = Integer.valueOf(uid).equals(zeile.get(0, Integer.class));
		return preset ? admin : eigener;
	}

	private static final String SPALTEN_SCHREIBEN = "titlesearch, exclude_titlesearch, include_tags, exclude_tags, "
			+ "include_tags_exclude, artistnids, uploaders, mode, bookmarked, lastheard, notheard, notvoted, score, myvotes, "
			+ "entriesperartist, ignore_entries_from_artists_voted_last_x_days, ignore_entries_from_artists_listened_last_x_days";

	private static Object[] werte(int uid, @Nullable String filtername, boolean preset, Filterkriterien k) {
		return new Object[] { uid, filtername, preset, k.titelsuche(), k.titelAusschluss(), liste(k.genres()),
				liste(k.genreAusschluss()), wahr(k.genresNegiert()), liste(k.artistnids()),
				k.uploader() == null || k.uploader().isEmpty() ? null
						: k.uploader().stream().map(Long::intValue).toArray(Integer[]::new),
				k.basisfilter(), wahr(k.gemerkt()), wahr(k.gehoert()), wahr(k.ungehoert()), wahr(k.unbewertet()),
				wahr(k.score()), liste(k.eigeneVotes()), k.setsProArtist(), k.ohneArtistsBewertetSeitTagen(),
				k.ohneArtistsGehoertSeitTagen() };
	}

	private static Integer @Nullable [] liste(@Nullable List<Integer> werte) {
		return werte == null || werte.isEmpty() ? null : werte.toArray(Integer[]::new);
	}

	private static boolean wahr(@Nullable Boolean wert) {
		return Boolean.TRUE.equals(wert);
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
