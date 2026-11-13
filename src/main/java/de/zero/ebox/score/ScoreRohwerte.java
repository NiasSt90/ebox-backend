package de.zero.ebox.score;

import static org.jooq.impl.DSL.field;

import java.util.HashMap;
import java.util.Map;

import org.jooq.DSLContext;
import org.jooq.Record2;
import org.jooq.ResultQuery;
import org.springframework.stereotype.Component;

/**
 * Rohwerte der fünf Teilwerte je aktivem Set, für einen Nutzer. Die Abfragen folgen Drupals Rechnern
 * ({@code MXL/includes/score_system/calculators}) Zeile für Zeile; nur {@code !uid} und {@code !vid} sind
 * Bind-Parameter, und die temporären Tabellen der Artist-Rechner sind CTEs.
 *
 * <p>Ergebnis wie Drupal: {@code round(wert · 10000 · vorzeichen)} je nid.
 */
@Component
class ScoreRohwerte {

	/** {@code SCORESCALE} ({@code constants.php}). */
	private static final double SKALA = 10000;

	/**
	 * Teilwerte 0 und 1 ({@code ScoreCalculatorGenre::calculate_score}). Drupal berechnet zusätzlich
	 * {@code setcount} und {@code listenvalue}, nutzt sie aber nicht; hier weggelassen.
	 */
	private static final String GENRE = """
			WITH
			    td AS (SELECT td.tid AS id, td.name AS name FROM term_data td WHERE td.vid = ?),
			    utv AS (SELECT tn.tid, COUNT(nv.*) AS cnt
			              FROM nodevote nv JOIN mischungxl_nodes mn ON mn.nid = nv.nid AND nv.vote %s JOIN term_node tn ON tn.nid = mn.nid
			             WHERE nv.uid = ?
			             GROUP BY tn.tid),
			    utl AS (SELECT tn.tid, COUNT(DISTINCT ml.nid) AS cnt
			              FROM mischungxl_listening ml JOIN mischungxl_nodes mn ON mn.nid = ml.nid
			              JOIN term_node tn ON tn.nid = mn.nid
			             WHERE ml.uid = ?
			             GROUP BY tn.tid)
			SELECT n.nid, coalesce(sum(uv.votevalue) / count(uv.votevalue), 0) AS score
			  FROM node n
			  LEFT JOIN term_node tn ON n.vid = tn.vid
			  LEFT JOIN term_data td ON td.tid = tn.tid
			  LEFT JOIN (SELECT id,
			                    CASE WHEN votecount = 0 OR listencount = 0 THEN 0
			                         ELSE (least(votecount, listencount)::FLOAT / listencount) END AS votevalue
			               FROM (SELECT td.id,
			                            COALESCE(utv.cnt, 0) AS votecount,
			                            COALESCE(utl.cnt, COALESCE(utv.cnt, 0)) AS listencount
			                       FROM td
			                       LEFT JOIN utv ON td.id = utv.tid
			                       LEFT JOIN utl ON td.id = utl.tid) lala) uv ON uv.id = td.tid
			 WHERE n.status = 1 AND n.type = 'mischungxl'
			 GROUP BY n.nid, n.title
			""";

	/**
	 * Teilwerte 2 und 4 ({@code Score02CalculatorNodeArtistVoted}): Artists mit eigenen guten (bzw.
	 * schlechten/neutralen) Votes, rekursiv über ähnliche Artists bis Tiefe 2 mit Dämpfung 0,85^Tiefe.
	 */
	private static final String ARTIST = """
			WITH RECURSIVE
			    tmp_uv AS (
			        WITH setcount AS (
			                 SELECT anid, count(nid) AS cnt
			                   FROM (SELECT unnest(mn.artistnids) AS anid, mn.nid
			                           FROM mischungxl_nodes mn JOIN node n ON n.nid = mn.nid
			                          WHERE n.status = 1) nodes
			                  GROUP BY anid),
			             goodvotes AS (
			                 SELECT nodes.anid, count(DISTINCT nv.nid) AS votecnt
			                   FROM nodevote nv
			                   JOIN (SELECT unnest(artistnids) AS anid, mn.nid
			                           FROM mischungxl_nodes mn JOIN node n ON n.nid = mn.nid
			                          WHERE n.status = 1) nodes ON nv.nid = nodes.nid AND nv.vote %s AND nv.uid = ?
			                  GROUP BY 1)
			        SELECT goodvotes.anid AS id,
			               goodvotes.votecnt AS votecnt,
			               CASE WHEN goodvotes.votecnt = 1 THEN 0.15
			                    WHEN setcount.cnt > 1 THEN least(log(setcount.cnt, goodvotes.votecnt), 1)
			                    ELSE least(goodvotes.votecnt / setcount.cnt, 0.75) END AS score
			          FROM goodvotes JOIN setcount USING (anid)),
			    x(anid_root, anid, score, depth, path, match, cycle) AS (
			        SELECT DISTINCT
			               mnartists.anid, mnartists.anid, uv.score::DOUBLE PRECISION, 1::DOUBLE PRECISION,
			               ARRAY[mnartists.anid], ARRAY[1::DOUBLE PRECISION], FALSE
			          FROM (SELECT DISTINCT unnest(artistnids) AS anid FROM mischungxl_nodes) mnartists
			          LEFT JOIN tmp_uv uv ON uv.id = mnartists.anid
			        UNION ALL
			        SELECT x.anid_root, p.nid_dst,
			               power(0.85, x.depth) * p.match * uv.score::DOUBLE PRECISION * LEAST(0.2 * uv.votecnt, 1),
			               x.depth + 1, x.path || p.nid_dst, x.match || p.match, p.nid_dst = ANY (path)
			          FROM x, mischungxl_term_artist_artist p
			          LEFT JOIN tmp_uv uv ON uv.id = p.nid_dst
			         WHERE p.nid_src = x.anid AND x.depth <= 2 AND NOT p.nid_dst = ANY (path) AND x.score IS NULL),
			    tmp_uv_score AS (SELECT anid_root, max(score) AS score FROM x GROUP BY anid_root)
			SELECT nodes.nid, max(us.score) AS score
			  FROM (SELECT n.nid, unnest(artistnids) AS anid
			          FROM mischungxl_nodes mn JOIN node n ON n.nid = mn.nid
			         WHERE n.status = 1) nodes
			  JOIN tmp_uv_score us ON us.anid_root = nodes.anid
			 GROUP BY nodes.nid
			""";

	/** Teilwert 3 ({@code Score03CalculatorAge}): je neuer, desto höher (kubisch seit Juni 2008). */
	private static final String ALTER = """
			WITH daten AS (
			    SELECT n.nid, n.created,
			           extract(EPOCH FROM now())::INTEGER AS nowdate,
			           extract(EPOCH FROM TIMESTAMP '2008-06-01')::INTEGER AS mindate
			      FROM mischungxl_nodes mn JOIN node n ON n.nid = mn.nid
			     WHERE n.status = 1)
			SELECT nid, power((created - mindate)::DOUBLE PRECISION / (nowdate - mindate), 3) AS score
			  FROM daten
			""";

	private final DSLContext dsl;

	ScoreRohwerte(DSLContext dsl) {
		this.dsl = dsl;
	}

	/** Teilwert 0 (gute Votes, Vorzeichen +) bzw. 1 (schlechte und neutrale Votes, Vorzeichen −). */
	Map<Integer, Double> genre(int uid, int vokabular, boolean schlecht) {
		String sql = GENRE.formatted(schlecht ? "<=3" : ">= 4");
		return lese(dsl.resultQuery(sql, vokabular, uid, uid).coerce(field("nid", Integer.class),
				field("score", Double.class)), schlecht ? -1 : 1, true);
	}

	/** Teilwert 2 (gute Votes, +) bzw. 4 (schlechte und neutrale Votes, −). */
	Map<Integer, Double> artist(int uid, boolean schlecht) {
		String sql = ARTIST.formatted(schlecht ? "<= 3" : ">= 4");
		return lese(dsl.resultQuery(sql, uid).coerce(field("nid", Integer.class),
				field("score", Double.class)), schlecht ? -1 : 1, false);
	}

	/** Teilwert 3; hängt nicht vom Nutzer ab. */
	Map<Integer, Double> alter() {
		return lese(dsl.resultQuery(ALTER).coerce(field("nid", Integer.class),
				field("score", Double.class)), 1, true);
	}

	/**
	 * @param vorzeichenVorDemRunden Genre/Alter: {@code round(score · 10000 · vorzeichen)}; Artist:
	 *        {@code round(score · 10000) · vorzeichen}. Ein fehlender Wert ({@code NULL}) zählt wie in PHP als 0.
	 */
	private static Map<Integer, Double> lese(ResultQuery<Record2<Integer, Double>> abfrage, int vorzeichen,
			boolean vorzeichenVorDemRunden) {
		Map<Integer, Double> werte = new HashMap<>();
		for (Record2<Integer, Double> r : abfrage) {
			double score = r.value2() == null ? 0 : r.value2();
			double wert = vorzeichenVorDemRunden ? ScoreNormalisierung.phpRunden(score * SKALA * vorzeichen)
					: ScoreNormalisierung.phpRunden(score * SKALA) * vorzeichen;
			werte.put(r.value1(), wert);
		}
		return werte;
	}
}
