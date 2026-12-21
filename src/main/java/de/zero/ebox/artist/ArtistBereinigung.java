package de.zero.ebox.artist;

import java.time.Instant;
import java.util.List;

import org.jooq.DSLContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import de.zero.ebox.media.Storage;
import de.zero.ebox.media.Storage.Bereich;

/**
 * Artist-Bereinigung (Block A, wie Drupals {@code mxlcron_del_unused_artists}/{@code mxlcron_del_evil_artists}):
 * Artists löschen, die an keinem aktiven Set hängen und kein ähnlicher Artist eines solchen sind (älter als 3 h), und
 * Artists mit unzulässigem Namen oder Alias.
 */
@Service
public class ArtistBereinigung {

	/** Neu angelegte oder geänderte Artists bleiben so lange stehen ({@code keepSeconds}). */
	static final int SCHONFRIST_SEKUNDEN = 3 * 60 * 60;

	private static final Logger log = LoggerFactory.getLogger(ArtistBereinigung.class);

	private final DSLContext dsl;

	private final Storage storage;

	public ArtistBereinigung(DSLContext dsl, Storage storage) {
		this.dsl = dsl;
		this.storage = storage;
	}

	/**
	 * {@code ArtistDao::get_artist_not_used}, nach nid sortiert. Abweichung von Drupal: blacklisted Artists bleiben, auch
	 * ohne Sets – sie verhindern, dass Erkennung oder Abgleich den Namen neu (als normalen Artist) anlegen.
	 */
	@Transactional(readOnly = true)
	public List<Integer> unbenutzte(int limit) {
		return dsl.resultQuery("""
				SELECT man.nid
				  FROM mischungxl_artist_nodes man
				  JOIN node n ON n.nid = man.nid
				  LEFT JOIN (WITH djs_with_sets AS (SELECT DISTINCT unnest(mn.artistnids) AS artistnid
				                                      FROM mischungxl_nodes mn JOIN node n ON n.nid = mn.nid
				                                     WHERE n.status = 1)
				             SELECT artistnid FROM djs_with_sets
				              UNION
				             SELECT t.nid_dst AS artistnid
				               FROM djs_with_sets JOIN mischungxl_term_artist_artist t ON artistnid = t.nid_src) good
				         ON man.nid = good.artistnid
				 WHERE good.artistnid IS NULL
				   AND man.artisttype IS DISTINCT FROM 'blacklisted'
				   AND n.changed < extract(epoch FROM now())::integer - ?
				   AND n.created < extract(epoch FROM now())::integer - ?
				 ORDER BY man.nid
				 LIMIT ?""", SCHONFRIST_SEKUNDEN, SCHONFRIST_SEKUNDEN, limit).fetch(0, Integer.class);
	}

	/** {@code ArtistDao::get_artist_evil}: Name oder Alias passt nicht zu {@code REGEX_ARTISTNAME_GOOD}. */
	@Transactional(readOnly = true)
	public List<Integer> unzulaessige(int limit) {
		return dsl.resultQuery("""
				SELECT DISTINCT nid FROM (SELECT nid, unnest(aliases) AS name FROM mischungxl_artist_nodes
				                          UNION
				                          SELECT an.nid, n.title AS name
				                            FROM mischungxl_artist_nodes an JOIN node n ON n.nid = an.nid) djs
				 WHERE djs.name !~* '^[a-z0-9 \\.()\\/é\\-äüöë&]*$'
				 ORDER BY nid
				 LIMIT ?""", limit).fetch(0, Integer.class);
	}

	/**
	 * Löscht einen Artist wie {@code node_delete} mit allen Hooks (Core, Taxonomie, Kommentare, pathauto, nodevote,
	 * {@code mischungxl_artist_delete}): Sets mit diesem Artist werden geändert ({@code node.changed}, {@code artistnids}),
	 * die Bilder nach dem Commit gelöscht.
	 *
	 * @return false, wenn es keinen Artist mit dieser nid gibt
	 */
	@Transactional
	public boolean loeschen(int nid) {
		Integer gibtEs = dsl.resultQuery("SELECT nid FROM mischungxl_artist_nodes WHERE nid = ?", nid).fetchOne(0, Integer.class);
		if (gibtEs == null) {
			return false;
		}
		int jetzt = (int) Instant.now().getEpochSecond();
		// mischungxl_artist_delete
		dsl.query("UPDATE node SET changed = ? WHERE nid IN (SELECT nid FROM mischungxl_nodes WHERE artistnids && ARRAY[?]::integer[])",
				jetzt, nid).execute();
		dsl.query("""
				UPDATE mischungxl_nodes SET artistnids = ARRAY(SELECT a FROM unnest(artistnids) a WHERE a <> ?)
				 WHERE artistnids && ARRAY[?]::integer[]""", nid, nid).execute();
		dsl.query("DELETE FROM mischungxl_term_artist_artist WHERE nid_src = ? OR nid_dst = ?", nid, nid).execute();
		dsl.query("DELETE FROM mischungxl_artist_nodes WHERE nid = ?", nid).execute();
		dsl.query("DELETE FROM ebox.artist_quelle WHERE nid = ?", nid).execute();
		// node_delete und nodeapi 'delete' der aktiven Module
		for (String tabelle : List.of("node", "node_revisions", "node_access", "term_node", "comments",
				"node_comment_statistics", "nodevote")) {
			dsl.query("DELETE FROM " + tabelle + " WHERE nid = ?", nid).execute();
		}
		dsl.query("DELETE FROM url_alias WHERE src IN (?, ?)", "node/" + nid, "node/" + nid + "/feed").execute();
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
				@Override
				public void afterCommit() {
					storage.verzeichnisLoeschen(Bereich.ARTIST, nid);
				}
			});
		}
		log.info("Artist gelöscht: nid {}", nid);
		return true;
	}
}
