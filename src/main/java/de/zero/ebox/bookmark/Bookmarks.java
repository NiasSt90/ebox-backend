package de.zero.ebox.bookmark;

import org.jooq.DSLContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code Bookmarks} wie Drupals {@code mischungxl_add_bookmark}/{@code mischungxl_del_bookmark} (Recherche 3.4).
 * Hinzufügen ändert {@code node.changed} nicht ({@code modifiedsets} findet es über den Bookmark-Zeitstempel),
 * Entfernen setzt {@code node.changed}, weil eine gelöschte Zeile sonst nicht im Delta-Sync auftaucht.
 */
@Service
public class Bookmarks {

	private final DSLContext dsl;

	public Bookmarks(DSLContext dsl) {
		this.dsl = dsl;
	}

	/** @return false, wenn es die Node nicht gibt (Drupal: {@code node_load} schlägt fehl) */
	@Transactional
	public boolean hinzufuegen(int uid, int nid, long zeitstempel) {
		if (!nodeExistiert(nid)) {
			return false;
		}
		dsl.execute("DELETE FROM mischungxl_bookmarks WHERE uid = ? AND nid = ?", uid, nid);
		// Nur Sets: Drupal versucht es auch bei anderen Nodes, scheitert dort am Fremdschlüssel und antwortet trotzdem
		if (dsl.resultQuery("SELECT 1 FROM mischungxl_nodes WHERE nid = ?", nid).fetchOne() != null) {
			dsl.execute("INSERT INTO mischungxl_bookmarks (uid, nid, timestamp) VALUES (?, ?, ?)", uid, nid, zeitstempel);
		}
		return true;
	}

	/** @return false, wenn es die Node nicht gibt */
	@Transactional
	public boolean entfernen(int uid, int nid, long jetzt) {
		if (!nodeExistiert(nid)) {
			return false;
		}
		dsl.execute("DELETE FROM mischungxl_bookmarks WHERE uid = ? AND nid = ?", uid, nid);
		dsl.execute("UPDATE node SET changed = ? WHERE nid = ?", jetzt, nid);
		return true;
	}

	private boolean nodeExistiert(int nid) {
		return dsl.resultQuery("SELECT 1 FROM node WHERE nid = ?", nid).fetchOne() != null;
	}
}
