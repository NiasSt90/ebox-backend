package de.zero.ebox.artist;

import java.util.Collection;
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

	/** Treffer der Artist-Suche für den Filter-Editor: {@code djid} ist der Wert für {@code djs[]}. */
	public record Treffer(int djid, int nid, String name) {
	}

	private static final String TREFFER = """
			SELECT an.djid, an.nid, n.title AS name
			  FROM mischungxl_artist_nodes an
			  JOIN node n ON n.nid = an.nid AND n.status = 1
			""";

	/**
	 * Aktive Artists, deren Name {@code teil} enthält (Groß-/Kleinschreibung egal, {@code %}/{@code _} wörtlich);
	 * Namen, die damit beginnen, zuerst.
	 */
	public List<Treffer> nachName(String teil, int limit) {
		String wort = teil.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
		return dsl.resultQuery(TREFFER + " WHERE n.title ILIKE '%' || ? || '%' ORDER BY n.title NOT ILIKE ? || '%', lower(n.title), an.djid LIMIT ?",
				wort, wort, limit).fetch(r -> new Treffer(r.get(0, Integer.class), r.get(1, Integer.class), r.get(2, String.class)));
	}

	/** Aktive Artists zu djids (z. B. um einen gespeicherten Filter anzuzeigen), nach Name. */
	public List<Treffer> nachDjids(Collection<Integer> djids) {
		if (djids.isEmpty()) {
			return List.of();
		}
		return dsl.resultQuery(TREFFER + " WHERE an.djid = ANY (?::integer[]) ORDER BY lower(n.title), an.djid",
				(Object) djids.toArray(Integer[]::new)).fetch(r -> new Treffer(r.get(0, Integer.class), r.get(1, Integer.class), r.get(2, String.class)));
	}
}
