package de.zero.ebox.artist;

import java.util.List;

import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Service;

/**
 * Suche nach Artists, die an mindestens einem aktiven Set hängen.
 *
 * <p>Artists sind eigene Drupal-Nodes; ein Set verweist über {@code mischungxl_nodes.artistnids} auf sie.
 */
@Service
public class ArtistSuche {

	/**
	 * Namen (kleingeschrieben, ohne Dubletten) der Artists aktiver Sets, die mit {@code praefix}
	 * beginnen. {@code %} und {@code _} im Präfix wirken als Platzhalter (ILIKE), wie in Drupal.
	 */
	private static final String DJ_NAMEN = """
			SELECT DISTINCT lower(ann.title) AS djname
			  FROM (SELECT unnest(mn.artistnids) AS nid
			          FROM mischungxl_nodes mn
			          JOIN node n ON mn.nid = n.nid AND n.status = 1) AS activeartists
			  JOIN node ann ON ann.nid = activeartists.nid
			 WHERE ann.title ILIKE ? || '%'
			""";

	private final DSLContext dsl;

	public ArtistSuche(DSLContext dsl) {
		this.dsl = dsl;
	}

	public long zaehleDjNamen(String praefix) {
		return dsl.fetchValue("SELECT count(*) FROM (" + DJ_NAMEN + ") t", praefix) instanceof Number n ? n.longValue() : 0;
	}

	/** Alphabetisch (Sortierung der Datenbank), ab {@code offset} höchstens {@code limit} Namen. */
	public List<String> djNamen(String praefix, long offset, long limit) {
		return dsl.resultQuery(DJ_NAMEN + " ORDER BY 1 LIMIT ? OFFSET ?", praefix, limit, offset)
				.fetch(DSL.field("djname", String.class));
	}
}
