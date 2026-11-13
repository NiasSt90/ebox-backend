package de.zero.ebox.comment;

import org.jooq.DSLContext;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Kommentare an Sets anlegen wie Drupals {@code comment_save} (Recherche 3.5): cid aus der Sequenz,
 * {@code thread} als Vancode, Statistik in {@code node_comment_statistics} neu berechnen. Zusätzlich
 * {@code node.changed = now} (behobener Bug: sonst sieht der Delta-Sync neue Kommentare nie).
 */
@Service
public class Kommentare {

	/** {@code COMMENT_PUBLISHED} – in Drupal 6 bedeutet 0 veröffentlicht. */
	public static final int VEROEFFENTLICHT = 0;

	public static final int NICHT_VEROEFFENTLICHT = 1;

	/** {@code COMMENT_NODE_READ_WRITE}: Kommentare an der Node erlaubt. */
	private static final int LESEN_SCHREIBEN = 2;

	private final DSLContext dsl;

	public Kommentare(DSLContext dsl) {
		this.dsl = dsl;
	}

	/** Ob an der Node kommentiert werden darf ({@code node.comment}); leer, wenn es sie nicht gibt. */
	@Transactional(readOnly = true)
	public @Nullable Boolean offen(int nid) {
		Integer modus = dsl.resultQuery("SELECT comment FROM node WHERE nid = ?", nid).fetchOne(0, Integer.class);
		return modus == null ? null : modus == LESEN_SCHREIBEN;
	}

	/**
	 * @param pid Elternkommentar oder 0
	 * @return die neue cid
	 */
	@Transactional
	public int anlegen(int nid, int pid, int uid, String name, String betreff, String text, int format, int status, long jetzt) {
		String thread = thread(nid, pid);
		int cid = dsl.resultQuery("""
				INSERT INTO comments (nid, pid, uid, subject, comment, format, hostname, timestamp, status, thread, name, mail, homepage)
				VALUES (?, ?, ?, ?, ?, ?, '', ?, ?, ?, ?, '', '') RETURNING cid
				""", nid, pid, uid, betreff, text, format, jetzt, status, thread, name).fetchOne(0, Integer.class);
		statistikNeu(nid);
		dsl.execute("UPDATE node SET changed = ? WHERE nid = ?", jetzt, nid);
		return cid;
	}

	/** {@code comment_save}: Thread-Feld für einen neuen Kommentar (Vancode je Ebene, mit {@code /} am Ende). */
	private String thread(int nid, int pid) {
		if (pid == 0) {
			String max = dsl.resultQuery("SELECT MAX(thread) FROM comments WHERE nid = ?", nid).fetchOne(0, String.class);
			return Vancode.aus(Vancode.zahl(ohneSchraegstrich(max)) + 1) + "/";
		}
		String eltern = ohneSchraegstrich(dsl.resultQuery("SELECT thread FROM comments WHERE cid = ?", pid).fetchOne(0, String.class));
		String max = dsl.resultQuery("SELECT MAX(thread) FROM comments WHERE thread LIKE ? AND nid = ?",
				eltern.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + ".%", nid).fetchOne(0, String.class);
		if (max == null || max.isEmpty()) {
			return eltern + "." + Vancode.aus(0) + "/";
		}
		String[] teile = ohneSchraegstrich(max).split("\\.");
		int tiefe = eltern.split("\\.").length;
		return eltern + "." + Vancode.aus(Vancode.zahl(teile[tiefe]) + 1) + "/";
	}

	private static String ohneSchraegstrich(@Nullable String thread) {
		return thread == null ? "" : thread.replaceAll("/+$", "");
	}

	/** {@code _comment_update_node_statistics}. */
	private void statistikNeu(int nid) {
		Integer anzahl = dsl.resultQuery("SELECT COUNT(cid) FROM comments WHERE nid = ? AND status = ?", nid, VEROEFFENTLICHT)
				.fetchOne(0, Integer.class);
		if (anzahl != null && anzahl > 0) {
			dsl.execute("""
					UPDATE node_comment_statistics s
					   SET comment_count = ?, last_comment_timestamp = c.timestamp,
					       last_comment_name = CASE WHEN c.uid <> 0 THEN '' ELSE c.name END, last_comment_uid = c.uid
					  FROM (SELECT timestamp, uid, name FROM comments WHERE nid = ? AND status = ? ORDER BY cid DESC LIMIT 1) c
					 WHERE s.nid = ?
					""", anzahl, nid, VEROEFFENTLICHT, nid);
		}
		else {
			dsl.execute("""
					UPDATE node_comment_statistics s SET comment_count = 0, last_comment_timestamp = n.created,
					       last_comment_name = '', last_comment_uid = n.uid
					  FROM node n WHERE n.nid = s.nid AND s.nid = ?
					""", nid);
		}
	}
}
