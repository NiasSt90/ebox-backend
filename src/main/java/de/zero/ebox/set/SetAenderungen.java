package de.zero.ebox.set;

import static de.zero.ebox.db.legacy.Tables.MISCHUNGXL_NODES;
import static de.zero.ebox.db.legacy.Tables.NODE;
import static org.jooq.impl.DSL.any;

import java.util.Collection;
import java.util.List;

import org.jooq.Condition;
import org.jooq.DSLContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Welche Sets es gibt und welche sich geändert haben – Grundlage für den Abgleich der Clients. */
@Service
public class SetAenderungen {

	/**
	 * Sets der Seite „geändert seit“, wie Drupals {@code modifiedsets} ({@code restapi.php}): Vereinigung aus
	 * <ol>
	 * <li>Sets mit {@code node.changed >= seit}</li>
	 * <li>Sets, deren <b>letzter</b> Play irgendeines Nutzers im Fenster {@code seit … bis} liegt</li>
	 * <li>Sets mit eigenem Bookmark ab {@code seit}</li>
	 * </ol>
	 */
	private static final String GEAENDERT = """
			SELECT DISTINCT nid
			  FROM (SELECT DISTINCT n.nid, n.status
			          FROM mischungxl_nodes mn
			          JOIN node n ON n.nid = mn.nid
			         WHERE n.changed >= ?
			        UNION
			        SELECT l.nid, (SELECT status FROM node n WHERE nid = l.nid) AS status
			          FROM mischungxl_listening l
			         GROUP BY l.nid
			        HAVING max(l.timestamp) >= ? AND max(l.timestamp) <= ?
			        UNION
			        SELECT b.nid, (SELECT status FROM node n WHERE nid = b.nid) AS status
			          FROM mischungxl_bookmarks b
			         WHERE b.timestamp >= ? AND uid = ?) la
			""";

	private final DSLContext dsl;

	public SetAenderungen(DSLContext dsl) {
		this.dsl = dsl;
	}

	/**
	 * @param seit Unix-Sekunden
	 * @param uid Nutzer der Bookmarks
	 * @param playsBis Plays zählen nur bis hierhin (jetzt minus Mindestpause)
	 * @param nurAktive nur aktive Sets (Drupal: bei {@code since == 0}); sonst auch deaktivierte – so
	 *        erfahren Clients von Deaktivierungen –, aber nie unfertige
	 * @return nids, Reihenfolge undefiniert
	 */
	@Transactional(readOnly = true)
	public List<Integer> geaendertSeit(long seit, int uid, long playsBis, boolean nurAktive) {
		// unfertige Sets (status 0, noch nie sichtbar) gelten nicht als deaktiviert: Clients erfahren nichts von ihnen
		String sql = GEAENDERT + (nurAktive ? " WHERE la.status = 1" : " WHERE " + SetHerkunft.nichtUnfertig("la.nid"));
		return dsl.resultQuery(sql, seit, seit, playsBis, seit, uid).fetch(0, Integer.class);
	}

	/**
	 * Aktive Sets ({@code mischungxl_nodes} mit aktiver Node), auf die angegebenen nids eingeschränkt;
	 * ohne Einschränkung alle. Reihenfolge undefiniert (wie Drupal ohne ORDER BY).
	 */
	@Transactional(readOnly = true)
	public List<Integer> aktiveSets(Collection<Integer> einschraenkung) {
		Condition bedingung = NODE.STATUS.eq(1);
		if (!einschraenkung.isEmpty()) {
			bedingung = bedingung.and(NODE.NID.eq(any(einschraenkung.toArray(Integer[]::new))));
		}
		return dsl.select(NODE.NID).from(MISCHUNGXL_NODES).join(NODE).on(NODE.NID.eq(MISCHUNGXL_NODES.NID))
				.where(bedingung).fetch(NODE.NID);
	}
}
