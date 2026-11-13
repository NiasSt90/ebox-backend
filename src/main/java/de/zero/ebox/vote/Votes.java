package de.zero.ebox.vote;

import org.jooq.DSLContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import de.zero.ebox.set.DrupalVariablen;

/**
 * Votes eines Nutzers ({@code nodevote}), wie Drupals {@code nodevote_vote} – aber ohne das anschließende
 * {@code node_save()} des ganzen Sets: Nach einer Änderung wird nur {@code node.changed} gesetzt, damit der
 * Delta-Sync das Set findet (Recherche „Logik in DB und Jobs“, 3.3).
 */
@Service
public class Votes {

	/** {@code NODEVOTE_MIN_SCORE}/{@code NODEVOTE_MAX_SCORE}. */
	public static final int MIN = 1;

	public static final int MAX = 5;

	/** Vorgabe von {@code variable_get(NODEVOTE_DAILY_THRESHOLD, 10)}. */
	private static final int TAGESLIMIT_STANDARD = 10;

	private final DSLContext dsl;

	private final DrupalVariablen variablen;

	public Votes(DSLContext dsl, DrupalVariablen variablen) {
		this.dsl = dsl;
		this.variablen = variablen;
	}

	/** Eigenen Vote löschen; {@code node.changed} wird trotzdem gesetzt (Drupal speichert das Set immer). */
	@Transactional
	public void loeschen(int uid, int nid, long jetzt) {
		dsl.execute("DELETE FROM nodevote WHERE uid = ? AND nid = ?", uid, nid);
		geaendert(nid, jetzt);
	}

	/**
	 * Vote 1–5 abgeben: vorhandenen ändern (mit {@code zeitstempel}), sonst neu anlegen, solange der Nutzer in
	 * den letzten 24 h unter dem Tageslimit liegt (gezählt über die gespeicherten, vom Client gelieferten
	 * Zeitstempel – wie Drupal); darüber wird still verworfen.
	 */
	@Transactional
	public void abgeben(int uid, int nid, int vote, long zeitstempel, long jetzt) {
		int geaendert = dsl.execute("UPDATE nodevote SET vote = ?, timestamp = ? WHERE uid = ? AND nid = ?", vote,
				zeitstempel, uid, nid);
		if (geaendert == 0) {
			int limit = variablen.ganzzahl("nodevote_daily_threshold", TAGESLIMIT_STANDARD);
			Integer heute = dsl.resultQuery("SELECT count(uid) FROM nodevote WHERE uid = ? AND timestamp > ?", uid,
					jetzt - 86400).fetchOne(0, Integer.class);
			if (heute != null && heute < limit) {
				dsl.execute("INSERT INTO nodevote (uid, nid, vote, timestamp) VALUES (?, ?, ?, ?)", uid, nid, vote, zeitstempel);
			}
		}
		geaendert(nid, jetzt);
	}

	/** Nur {@code node.changed}: Drupal speichert nach jedem Vote-Aufruf das Set, auch ohne Änderung. */
	@Transactional
	public void nurGeaendert(int nid, long jetzt) {
		geaendert(nid, jetzt);
	}

	private void geaendert(int nid, long jetzt) {
		dsl.execute("UPDATE node SET changed = ? WHERE nid = ?", jetzt, nid);
	}
}
