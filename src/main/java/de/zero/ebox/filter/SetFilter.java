package de.zero.ebox.filter;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jooq.DSLContext;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import de.zero.ebox.filter.Filterkriterien.Basisfilter;

/**
 * Wählt Sets nach {@link Filterkriterien} aus, wie Drupals {@code listsets_search_create_query}
 * ({@code MXL/includes/listings/listings_mischungxlnodes.php}). Nur aktive Sets.
 *
 * <p>Die Abfrage folgt dem Drupal-SQL Baustein für Baustein und nutzt dieselben Views und Funktionen
 * ({@code view_mischungxl_nodes}, {@code view_mischungxl_djrating}, {@code view_mischungxl_nodes_to_delete},
 * {@code mxl_get_tree_terms}); alle Werte gehen als Bind-Parameter hinein. Wo Drupal ungültiges SQL
 * erzeugt und deshalb nichts liefert, liefert auch diese Klasse nichts (jeweils kommentiert).
 */
@Service
public class SetFilter {

	private static final Logger LOG = LoggerFactory.getLogger(SetFilter.class);

	/**
	 * Score eines Sets für den Nutzer: Summe der Teilwerte. Ticket E1/05 ersetzt das durch die
	 * gewichtete Summe; bei gleichen Gewichten bleibt die Reihenfolge dieselbe.
	 */
	static final String SCORE = "(SELECT sum(s) FROM unnest(score.score) AS s)";

	/** Wie Drupals {@code preg_match('/^\/(.*)\/$/')}: {@code /…/} ist ein Regulärer Ausdruck. */
	private static final Pattern REGEX_SUCHE = Pattern.compile("^/(.*)/$", Pattern.UNIX_LINES);

	private static final Pattern SERIALISIERTE_ZAHL = Pattern.compile("^(?:s:\\d+:\"|i:)\\s*([+-]?\\d+)");

	private final DSLContext dsl;

	public SetFilter(DSLContext dsl) {
		this.dsl = dsl;
	}

	/** Eine Seite der Ergebnisliste. */
	public record Seite(long limit, long offset) {
	}

	/**
	 * nids für die Set-Liste ({@code GET mischungxl}), sortiert wie Drupal ({@code getOrderClause}).
	 *
	 * @param uid Nutzer für Votes, Bookmarks, Plays und Score (0 = anonym)
	 */
	@Transactional(readOnly = true)
	public List<Integer> suche(Filterkriterien kriterien, int uid, Seite seite) {
		Optional<Abfrage> abfrage = aufbauen(kriterien, uid, List.of());
		Optional<String> sortierung = sortierung(kriterien);
		if (abfrage.isEmpty() || sortierung.isEmpty()) {
			return List.of();
		}
		Abfrage a = abfrage.get();
		a.sql.append(' ').append(sortierung.get()).append(" LIMIT ? OFFSET ?");
		a.binds.add(seite.limit());
		a.binds.add(seite.offset());
		return ausfuehren(a);
	}

	/**
	 * nids im Filter für den Abgleich der App ({@code filtercheck}), neueste zuerst.
	 *
	 * @param einschraenkung nur diese nids; leer = alle
	 * @param vor nur Sets mit {@code created} davor; Drupal wertet das nur zusammen mit
	 *        {@code setsProArtist} aus (sonst ungültiges SQL), hier gilt es immer
	 * @param limit höchstens so viele
	 */
	@Transactional(readOnly = true)
	public List<Integer> imFilter(Filterkriterien kriterien, int uid, Collection<Integer> einschraenkung,
			@Nullable BigDecimal vor, @Nullable Long limit) {
		Optional<Abfrage> abfrage = aufbauen(kriterien, uid, einschraenkung);
		if (abfrage.isEmpty()) {
			return List.of();
		}
		Abfrage a = abfrage.get();
		if (vor != null) {
			a.sql.append(kriterien.groesserNull(kriterien.setsProArtist()) ? " AND" : " WHERE").append(" a.created < ?");
			a.binds.add(vor);
		}
		a.sql.append(" ORDER BY created DESC");
		if (limit != null) {
			a.sql.append(" LIMIT ?");
			a.binds.add(limit);
		}
		return ausfuehren(a);
	}

	private List<Integer> ausfuehren(Abfrage a) {
		try {
			return dsl.resultQuery(a.sql.toString(), a.binds.toArray()).fetch(0, Integer.class);
		}
		catch (RuntimeException e) {
			if (sqlState(e).equals("2201B")) {
				// ungültiger regulärer Ausdruck aus s=/…/: Drupal liefert dann eine leere Liste
				LOG.debug("Ungültiger regulärer Ausdruck in der Titelsuche: {}", e.getMessage());
				return List.of();
			}
			throw e;
		}
	}

	private static String sqlState(Throwable fehler) {
		for (Throwable t = fehler; t != null; t = t.getCause()) {
			if (t instanceof SQLException sql && sql.getSQLState() != null) {
				return sql.getSQLState();
			}
		}
		return "";
	}

	/** {@code getOrderClause}; leer, wo Drupal auf eine nicht ausgewählte Spalte sortiert. */
	private static Optional<String> sortierung(Filterkriterien k) {
		if (k.ist(k.gehoert())) {
			return Optional.of("ORDER BY a.lastheard DESC");
		}
		if (k.ist(k.score())) {
			return Optional.of("ORDER BY a.score DESC");
		}
		int basisfilter = k.basisfilter() == null ? Basisfilter.ALLE : k.basisfilter();
		return switch (basisfilter) {
			// Drupal sortiert hier nach a.mytimestamp, wählt die Spalte aber nur bei 4 aus: ungültiges SQL
			case Basisfilter.SELBST_BEWERTET -> Optional.empty();
			case Basisfilter.MEINE_BEST_OF -> Optional.of("ORDER BY a.mytimestamp DESC NULLS LAST, a.nid DESC");
			case Basisfilter.NEU_GUT_BEWERTET -> Optional.of("ORDER BY a.firstgoodvotestimestamp DESC NULLS LAST, a.nid DESC");
			case Basisfilter.ZU_LOESCHEN -> Optional.of("ORDER BY a.delorder ASC NULLS LAST, a.nid DESC");
			default -> Optional.of("ORDER BY a.created DESC NULLS LAST, a.nid DESC");
		};
	}

	private Optional<Abfrage> aufbauen(Filterkriterien k, int uid, Collection<Integer> einschraenkung) {
		int basisfilter = k.basisfilter() == null ? Basisfilter.ALLE : k.basisfilter();
		boolean score = k.ist(k.score());
		boolean proArtist = k.groesserNull(k.setsProArtist());
		Abfrage a = new Abfrage();

		a.sql.append("SELECT a.nid");
		if (basisfilter == Basisfilter.ZU_LOESCHEN) {
			a.sql.append(", a.delorder");
		}
		if (score) {
			a.sql.append(", a.score");
		}
		a.sql.append(" FROM (SELECT n.nid, n.created, n.setcreated, n.duration, lh.lastheard");
		if (basisfilter == Basisfilter.NEU_GUT_BEWERTET) {
			a.sql.append(", firstgoodvotes.timestamp AS firstgoodvotestimestamp");
		}
		if (basisfilter == Basisfilter.ZU_LOESCHEN) {
			a.sql.append(", to_backup.delorder");
		}
		if (basisfilter == Basisfilter.MEINE_BEST_OF) {
			a.sql.append(", my.timestamp AS mytimestamp");
		}
		if (score) {
			a.sql.append(", ").append(SCORE).append(" AS score");
		}
		if (proArtist) {
			a.sql.append(", row_number() OVER (PARTITION BY n.artistnids[1] ORDER BY ").append(SCORE).append(" DESC) AS artistindex");
		}

		a.sql.append("\nFROM view_mischungxl_nodes n");
		if (score || proArtist) {
			a.sql.append("\nJOIN mischungxl_scores score ON (n.nid = score.nid AND score.uid = ?)");
			a.binds.add(uid);
		}
		if (k.ist(k.gemerkt())) {
			a.sql.append("\nJOIN mischungxl_bookmarks b ON (n.nid = b.nid AND b.uid = ?)");
			a.binds.add(uid);
		}
		a.sql.append("\nLEFT JOIN users u ON (n.uid = u.uid)");
		a.sql.append("\nLEFT JOIN nodevote my ON (my.uid = ? AND n.nid = my.nid)");
		a.binds.add(uid);
		a.sql.append("\nLEFT JOIN (SELECT nid, max(timestamp) AS lastheard FROM mischungxl_listening WHERE uid = ? GROUP BY nid) lh ON (n.nid = lh.nid)");
		a.binds.add(uid);
		if (basisfilter == Basisfilter.NEU_GUT_BEWERTET) {
			a.sql.append("""

					JOIN (SELECT nid, vote, uid, timestamp
					        FROM (SELECT n.nid, n.vote, n.uid, n.timestamp,
					                     row_number() OVER (PARTITION BY n.nid ORDER BY n.timestamp) AS row
					                FROM mischungxl_nodes mn JOIN nodevote n ON n.nid = mn.nid WHERE n.vote > 3) votes
					       WHERE votes.row = 1) firstgoodvotes ON firstgoodvotes.nid = n.nid""");
		}
		if (basisfilter == Basisfilter.ZU_LOESCHEN) {
			a.sql.append("""

					JOIN (SELECT nid, row_number() OVER (PARTITION BY null) AS delorder
					        FROM view_mischungxl_nodes_to_delete) to_backup ON to_backup.nid = n.nid""");
		}

		a.sql.append("\nWHERE TRUE");
		titelsuche(a, k.titelsuche());
		if (!eigeneVotes(a, k.eigeneVotes())) {
			return Optional.empty();
		}
		titelAusschluss(a, k.titelAusschluss());
		genres(a, k);
		if (k.genreAusschluss() != null) {
			// Drupal verwirft nur leere Werte und "0" (array_filter auf die Rohwerte); ein Text wie "abc" wird zu
			// tid 0, und mxl_get_tree_terms(0) umfasst alle Begriffe der obersten Ebene
			List<Integer> tids = k.genreAusschluss().stream().filter(t -> t != null).toList();
			if (!tids.isEmpty()) {
				a.sql.append("\nAND NOT (");
				oderBaum(a, tids);
				a.sql.append(")");
			}
		}
		if (k.uploader() != null && !k.uploader().isEmpty()) {
			a.sql.append("\nAND u.uid = ANY (?::bigint[])");
			a.binds.add(k.uploader().toArray(Long[]::new));
		}
		if (k.artistnids() != null) {
			if (k.artistnids().isEmpty()) {
				// Drupal: unbekannte djids heben den Artist-Filter auf (alle Sets); behoben: keine Treffer
				return Optional.empty();
			}
			a.sql.append("\nAND n.artistnids && ?::integer[]");
			a.binds.add(k.artistnids().toArray(Integer[]::new));
		}
		if (!einschraenkung.isEmpty()) {
			a.sql.append("\nAND n.nid = ANY (?::integer[])");
			a.binds.add(einschraenkung.toArray(Integer[]::new));
		}
		basisfilter(a, basisfilter, uid);
		a.sql.append("\nAND n.status = 1");
		if (k.ist(k.gehoert())) {
			a.sql.append("\nAND NOT lh.lastheard IS NULL");
		}
		if (k.ist(k.ungehoert())) {
			a.sql.append("\nAND lh.lastheard IS NULL");
		}
		if (k.ist(k.unbewertet())) {
			a.sql.append("\nAND my.nid IS NULL");
		}
		if (k.groesserNull(k.ohneArtistsBewertetSeitTagen())) {
			a.sql.append("""

					AND n.nid NOT IN (SELECT DISTINCT ndel.nid
					                    FROM nodevote nv
					                    JOIN mischungxl_nodes n ON n.nid = nv.nid
					                    JOIN mischungxl_nodes ndel ON ndel.artistnids && n.artistnids
					                   WHERE nv.uid = ? AND nv.timestamp > extract(EPOCH FROM (now() - ? * INTERVAL '1 DAY')))""");
			a.binds.add(uid);
			a.binds.add(k.ohneArtistsBewertetSeitTagen());
		}
		if (k.groesserNull(k.ohneArtistsGehoertSeitTagen())) {
			a.sql.append("""

					AND n.nid NOT IN (SELECT DISTINCT ndel.nid
					                    FROM mischungxl_listening nl
					                    JOIN mischungxl_nodes n ON n.nid = nl.nid
					                    JOIN mischungxl_nodes ndel ON ndel.artistnids && n.artistnids
					                   WHERE nl.uid = ? AND nl.timestamp > extract(EPOCH FROM (now() - ? * INTERVAL '1 DAY')))""");
			a.binds.add(uid);
			a.binds.add(k.ohneArtistsGehoertSeitTagen());
		}
		a.sql.append(") a");
		if (proArtist) {
			a.sql.append(" WHERE a.artistindex <= ?");
			a.binds.add(k.setsProArtist());
		}
		return Optional.of(a);
	}

	/** PHP-Wahrheitswert eines Strings: {@code ""} und {@code "0"} sind falsch. */
	private static boolean wahr(@Nullable String text) {
		return text != null && !text.isEmpty() && !text.equals("0");
	}

	private static void titelsuche(Abfrage a, @Nullable String suche) {
		if (!wahr(suche)) {
			return;
		}
		Matcher regex = REGEX_SUCHE.matcher(suche);
		String vergleich;
		String wert;
		if (regex.matches()) {
			vergleich = "~*";
			wert = regex.group(1);
		}
		else {
			vergleich = "ILIKE";
			wert = likeMuster(suche);
		}
		a.sql.append("\nAND (title ").append(vergleich).append(" ? OR fulltitle ").append(vergleich).append(" ?")
				.append(" OR n.artistnids && (SELECT array_agg(an.nid) FROM mischungxl_artist_nodes an JOIN node n ON an.nid = n.nid")
				.append(" WHERE n.title ").append(vergleich).append(" ? OR array_to_string(an.aliases, ' ') ")
				.append(vergleich).append(" ?))");
		for (int i = 0; i < 4; i++) {
			a.binds.add(wert);
		}
	}

	private static void titelAusschluss(Abfrage a, @Nullable String ausschluss) {
		if (!wahr(ausschluss)) {
			return;
		}
		Matcher regex = REGEX_SUCHE.matcher(ausschluss);
		String vergleich = regex.matches() ? "~*" : "ILIKE";
		String wert = regex.matches() ? regex.group(1) : likeMuster(ausschluss);
		a.sql.append("\nAND NOT (title ").append(vergleich).append(" ? OR fulltitle ").append(vergleich).append(" ?)");
		a.binds.add(wert);
		a.binds.add(wert);
	}

	/**
	 * {@code '%…%'} mit Leerzeichen, {@code *} und {@code %} als Platzhalter, wie Drupals
	 * {@code str_replace(array(' ', '*', '%'), '%%', …)} (mehrfache {@code %} wirken wie eines).
	 */
	private static String likeMuster(String suche) {
		return "%" + suche.replace(" ", "%%").replace("*", "%%").replace("%", "%%") + "%";
	}

	/** @return false, wenn Drupal ungültiges SQL baut ({@code AND ()} ohne gültigen Wert) */
	private static boolean eigeneVotes(Abfrage a, @Nullable List<Integer> votes) {
		if (votes == null || votes.isEmpty()) {
			return true;
		}
		List<String> teile = new ArrayList<>();
		for (Integer vote : votes) {
			if (vote == null) {
				continue;
			}
			if (vote == 0) {
				teile.add("my.vote IS NULL");
			}
			else if (vote >= 1 && vote <= 5) {
				teile.add("my.vote = ?");
				a.binds.add(vote);
			}
		}
		if (teile.isEmpty()) {
			return false;
		}
		a.sql.append("\nAND (").append(String.join(" OR ", teile)).append(")");
		return true;
	}

	/** Genres und Tags getrennt: je Vokabular ODER, untereinander UND; {@code genresNegiert} kehrt jede Gruppe um. */
	private void genres(Abfrage a, Filterkriterien k) {
		if (k.genres() == null) {
			return;
		}
		List<Integer> gewaehlt = k.genres().stream().filter(t -> t != null && t != 0).toList();
		if (gewaehlt.isEmpty()) {
			return;
		}
		String nicht = k.ist(k.genresNegiert()) ? "NOT " : "";
		for (String variable : List.of("mischungxl_tax_vocabulary", "mischungxl_artist_tax_vocabulary")) {
			Set<Integer> vokabular = tidsDesVokabulars(variable);
			List<Integer> tids = gewaehlt.stream().filter(vokabular::contains).toList();
			if (!tids.isEmpty()) {
				a.sql.append("\nAND ").append(nicht).append("(");
				oderBaum(a, tids);
				a.sql.append(")");
			}
		}
	}

	private static void oderBaum(Abfrage a, List<Integer> tids) {
		for (int i = 0; i < tids.size(); i++) {
			a.sql.append(i == 0 ? "" : " OR ").append("tids && (SELECT mxl_get_tree_terms(?))");
			a.binds.add(tids.get(i));
		}
	}

	private Set<Integer> tidsDesVokabulars(String variable) {
		String serialisiert = dsl.resultQuery("SELECT value FROM variable WHERE name = ?", variable).fetchOne(0, String.class);
		Matcher zahl = serialisiert == null ? null : SERIALISIERTE_ZAHL.matcher(serialisiert);
		int vid = zahl != null && zahl.find() ? Integer.parseInt(zahl.group(1)) : 0;
		return new HashSet<>(dsl.resultQuery("SELECT tid FROM term_data WHERE vid = ?", vid).fetch(0, Integer.class));
	}

	private static void basisfilter(Abfrage a, int basisfilter, int uid) {
		String djsMitBewertung = """
				(SELECT djs.artistnid FROM (SELECT * FROM view_mischungxl_djrating%s) djs
				  GROUP BY djs.artistnid HAVING sum(djs.rating) %s 0 AND count(djs.vote) >= 2)""";
		String eigene = " WHERE uid = ?";
		switch (basisfilter) {
			case Basisfilter.UNBEWERTET_VON_ALLEN -> a.sql.append("\nAND (votecount = 0)");
			case Basisfilter.SELBST_BEWERTET -> a.sql.append("\nAND (NOT my.nid IS NULL)");
			case Basisfilter.NUR_FREMD_BEWERTET -> a.sql.append("\nAND (my.nid IS NULL AND votecount > 0)");
			case Basisfilter.MEINE_BEST_OF -> a.sql.append("\nAND (my.vote = 5)");
			case Basisfilter.FREMDE_BEST_OF -> a.sql.append("\nAND (my.nid IS NULL AND avgvote >= 4)");
			case Basisfilter.MEINE_DJ_FAVORITEN -> {
				a.sql.append("\nAND (my.nid IS NULL AND n.artistnids && array").append(djsMitBewertung.formatted(eigene, ">")).append(")");
				a.binds.add(uid);
			}
			case Basisfilter.MEINE_GOLDMINE -> {
				a.sql.append("\nAND (my.nid IS NULL AND (n.artistnids IS NULL OR array_length(n.artistnids, 1) = 0 OR NOT n.artistnids && ARRAY")
						.append(djsMitBewertung.formatted(eigene, "<")).append("))");
				a.binds.add(uid);
			}
			case Basisfilter.MANITOBA_DJ_FAVORITEN ->
				a.sql.append("\nAND (my.nid IS NULL AND n.artistnids && array").append(djsMitBewertung.formatted("", ">")).append(")");
			case Basisfilter.MANITOBA_GOLDMINE ->
				a.sql.append("\nAND (my.nid IS NULL AND (n.artistnids IS NULL OR array_length(n.artistnids, 1) = 0 OR NOT n.artistnids && ARRAY")
						.append(djsMitBewertung.formatted("", "<")).append("))");
			case Basisfilter.UNBEWERTETE_DJS -> {
				a.sql.append("\nAND (my.nid IS NULL AND (n.artistnids IS NULL OR array_length(n.artistnids, 1) = 0 OR NOT n.artistnids && ARRAY")
						.append(djsMitBewertung.formatted(eigene, "!=")).append("))");
				a.binds.add(uid);
			}
			default -> {
				// 0, 10, 12, 13 und unbekannte Werte: keine Bedingung (12 und 13 wirken über den JOIN)
			}
		}
	}

	private static final class Abfrage {

		final StringBuilder sql = new StringBuilder();

		final List<Object> binds = new ArrayList<>();
	}
}
