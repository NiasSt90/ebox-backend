package de.zero.ebox.node;

import static de.zero.ebox.db.legacy.Tables.NODE;
import static de.zero.ebox.db.legacy.Tables.NODE_COMMENT_STATISTICS;
import static de.zero.ebox.db.legacy.Tables.NODE_REVISIONS;

import org.jooq.DSLContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Legt Nodes an und ändert ihren Titel so, wie Drupal 6 es tut ({@code node_save}, {@code comment_nodeapi}), ohne
 * {@code url_alias} (E6-Spec: neue Sets und Artists bekommen keinen Alias) und ohne Suchindex.
 */
@Service
public class DrupalNodes {

	/** Node-Typen von mischungxl mit ihren Vorgaben (aus den Live-Daten). */
	public enum Typ {
		SET("mischungxl", 2), ARTIST("mischungxlartist", 0);

		private final String name;

		/** {@code node.comment}: 2 = Kommentare offen, 0 = aus */
		private final int kommentare;

		Typ(String name, int kommentare) {
			this.name = name;
			this.kommentare = kommentare;
		}
	}

	private final DSLContext dsl;

	public DrupalNodes(DSLContext dsl) {
		this.dsl = dsl;
	}

	/**
	 * Neuer Node samt erster Revision und Kommentar-Statistik.
	 *
	 * @param jetzt Unix-Sekunden für {@code created}/{@code changed}
	 * @return nid
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public int anlegen(Typ typ, String titel, int uid, int status, int jetzt) {
		int nid = dsl.resultQuery("SELECT nextval('public.node_nid_seq')").fetchOne(0, Integer.class);
		int vid = dsl.resultQuery("SELECT nextval('public.node_revisions_vid_seq')").fetchOne(0, Integer.class);
		dsl.insertInto(NODE_REVISIONS)
				.set(NODE_REVISIONS.NID, nid).set(NODE_REVISIONS.VID, vid).set(NODE_REVISIONS.UID, uid)
				.set(NODE_REVISIONS.TITLE, titel).set(NODE_REVISIONS.BODY, "").set(NODE_REVISIONS.TEASER, "")
				.set(NODE_REVISIONS.LOG, "").set(NODE_REVISIONS.TIMESTAMP, jetzt).set(NODE_REVISIONS.FORMAT, 0)
				.execute();
		dsl.insertInto(NODE)
				.set(NODE.NID, nid).set(NODE.VID, vid).set(NODE.TYPE, typ.name).set(NODE.LANGUAGE, "de")
				.set(NODE.TITLE, titel).set(NODE.UID, uid).set(NODE.STATUS, status)
				.set(NODE.CREATED, jetzt).set(NODE.CHANGED, jetzt).set(NODE.COMMENT, typ.kommentare)
				.set(NODE.PROMOTE, 0).set(NODE.MODERATE, 0).set(NODE.STICKY, 0).set(NODE.TNID, 0).set(NODE.TRANSLATE, 0)
				.execute();
		dsl.insertInto(NODE_COMMENT_STATISTICS)
				.set(NODE_COMMENT_STATISTICS.NID, nid).set(NODE_COMMENT_STATISTICS.LAST_COMMENT_TIMESTAMP, jetzt)
				.setNull(NODE_COMMENT_STATISTICS.LAST_COMMENT_NAME).set(NODE_COMMENT_STATISTICS.LAST_COMMENT_UID, uid)
				.set(NODE_COMMENT_STATISTICS.COMMENT_COUNT, 0)
				.execute();
		return nid;
	}

	/** Titel in {@code node} und der aktuellen Revision ({@code updateNodeTitleInDb}). */
	@Transactional(propagation = Propagation.MANDATORY)
	public void titelSetzen(int nid, String titel) {
		dsl.update(NODE).set(NODE.TITLE, titel).where(NODE.NID.eq(nid)).execute();
		dsl.update(NODE_REVISIONS).set(NODE_REVISIONS.TITLE, titel)
				.where(NODE_REVISIONS.NID.eq(nid), NODE_REVISIONS.VID.eq(dsl.select(NODE.VID).from(NODE).where(NODE.NID.eq(nid))))
				.execute();
	}

	/** {@code node.changed} = jetzt: Clients holen das Set beim nächsten Abgleich neu. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void geaendert(int nid, int jetzt) {
		dsl.update(NODE).set(NODE.CHANGED, jetzt).where(NODE.NID.eq(nid)).execute();
	}
}
