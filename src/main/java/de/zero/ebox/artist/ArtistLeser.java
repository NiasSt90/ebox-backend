package de.zero.ebox.artist;

import static de.zero.ebox.db.legacy.Tables.MISCHUNGXL_ARTIST_NODES;
import static de.zero.ebox.db.legacy.Tables.MISCHUNGXL_TERM_ARTIST_ARTIST;
import static de.zero.ebox.db.legacy.Tables.NODE;
import static de.zero.ebox.db.legacy.Tables.NODE_REVISIONS;
import static de.zero.ebox.db.legacy.Tables.TERM_DATA;
import static de.zero.ebox.db.legacy.Tables.TERM_NODE;
import static de.zero.ebox.db.legacy.Tables.USERS;
import static de.zero.ebox.db.legacy.Tables.VOCABULARY;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jooq.DSLContext;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Liest Artists (eigene Drupal-Nodes mit Zusatzdaten in {@code mischungxl_artist_nodes}). */
@Service
public class ArtistLeser {

	/** Node-Typ der Artists. */
	public static final String TYP_ARTIST = "mischungxlartist";

	private final DSLContext dsl;

	public ArtistLeser(DSLContext dsl) {
		this.dsl = dsl;
	}

	/**
	 * Eine Node mit Artist-Daten, wie {@code node_load} + {@code mischungxl_artist_load}. Leer, wenn
	 * die Node nicht ladbar ist (fehlt, ohne Eigentümer oder Revision).
	 */
	@Transactional(readOnly = true)
	public Optional<ArtistDetails> lade(int nid) {
		var basis = dsl.select(NODE.NID, NODE.VID, NODE.TYPE, NODE.TITLE).from(NODE)
				.join(USERS).on(USERS.UID.eq(NODE.UID))
				.join(NODE_REVISIONS).on(NODE_REVISIONS.VID.eq(NODE.VID))
				.where(NODE.NID.eq(nid)).fetchOptional();
		if (basis.isEmpty()) {
			return Optional.empty();
		}
		var n = basis.get();
		Map<Integer, Begriff> begriffe = new LinkedHashMap<>();
		dsl.select(TERM_DATA.TID, TERM_DATA.VID, TERM_DATA.NAME, TERM_DATA.DESCRIPTION, TERM_DATA.WEIGHT, VOCABULARY.WEIGHT)
				.from(TERM_NODE).join(TERM_DATA).on(TERM_DATA.TID.eq(TERM_NODE.TID))
				.join(VOCABULARY).on(VOCABULARY.VID.eq(TERM_DATA.VID))
				.where(TERM_NODE.VID.eq(n.value2()))
				.orderBy(VOCABULARY.WEIGHT, TERM_DATA.WEIGHT, TERM_DATA.NAME)
				.forEach(r -> begriffe.putIfAbsent(r.value1(),
						new Begriff(r.value1(), r.value2(), r.value3(), r.value4(), r.value5(), r.value6())));
		if (!TYP_ARTIST.equals(n.value3())) {
			return Optional.of(new ArtistDetails(n.value1(), n.value4(), false, null, null, null, null,
					List.copyOf(begriffe.values()), List.of()));
		}
		var a = MISCHUNGXL_ARTIST_NODES;
		var zusatz = dsl.select(a.DJID, a.COUNTRY, a.LASTFM_ARTISTINFO_TIMESTAMP, a.LASTFM_ARTISTINFO).from(a)
				.where(a.NID.eq(nid)).fetchOptional();
		var s = MISCHUNGXL_TERM_ARTIST_ARTIST;
		List<Aehnlich> aehnliche = dsl.select(s.MATCH, s.NID_DST).from(s).where(s.NID_SRC.eq(nid))
				.orderBy(s.MATCH.desc())
				.fetch(r -> new Aehnlich(r.value1(), r.value2()));
		return Optional.of(new ArtistDetails(n.value1(), n.value4(), true,
				zusatz.map(z -> z.value1()).orElse(null), zusatz.map(z -> z.value2()).orElse(null),
				zusatz.map(z -> z.value3()).orElse(null), zusatz.map(z -> z.value4()).orElse(null),
				List.copyOf(begriffe.values()), aehnliche));
	}

	/** nids der Artists mit dieser (Legacy-)djid. */
	@Transactional(readOnly = true)
	public List<Integer> nidsZuDjid(int djid) {
		return dsl.selectDistinct(MISCHUNGXL_ARTIST_NODES.NID).from(MISCHUNGXL_ARTIST_NODES)
				.where(MISCHUNGXL_ARTIST_NODES.DJID.eq(djid)).fetch(MISCHUNGXL_ARTIST_NODES.NID);
	}

	/** artistnids zu (Legacy-)djids, wie Drupals {@code ArtistDao::wandleInArtistNids}; unbekannte fehlen. */
	@Transactional(readOnly = true)
	public List<Integer> artistnidsZuDjids(Collection<Long> djids) {
		if (djids.isEmpty()) {
			return List.of();
		}
		return dsl.resultQuery("SELECT DISTINCT an.nid FROM mischungxl_artist_nodes an WHERE an.djid = ANY (?::bigint[])",
				(Object) djids.toArray(Long[]::new)).fetch(0, Integer.class);
	}

	/**
	 * (Legacy-)djids zu artistnids, wie Drupals {@code ArtistDao::wandleInDjIds}; Reihenfolge wie
	 * Drupal ({@code DISTINCT} ohne Sortierung).
	 */
	@Transactional(readOnly = true)
	public List<Integer> djidsZuArtistnids(Collection<Integer> artistnids) {
		if (artistnids.isEmpty()) {
			return List.of();
		}
		return dsl.resultQuery("SELECT DISTINCT an.djid FROM mischungxl_artist_nodes an WHERE ?::integer[] && ARRAY[nid]",
				(Object) artistnids.toArray(Integer[]::new)).fetch(0, Integer.class);
	}

	/**
	 * djids aktiver Artist-Nodes, die an einem Set hängen und deren Last.fm-Daten nach {@code seit}
	 * aktualisiert wurden (Drupal: {@code modifiedartists}, Grenze {@code >}).
	 */
	@Transactional(readOnly = true)
	public List<Integer> lastfmAktualisiertSeit(long seit) {
		return dsl.resultQuery("""
				SELECT DISTINCT an.djid
				  FROM mischungxl_artist_nodes an
				  JOIN (SELECT unnest(artistnids) AS artistnid, mn.nid FROM mischungxl_nodes mn) na ON an.nid = na.artistnid
				  JOIN node n ON an.nid = n.nid AND n.status = 1
				 WHERE an.lastfm_artistinfo_timestamp > ?
				""", seit).fetch(0, Integer.class);
	}

	/**
	 * @param istArtist ob die Node ein Artist ist; sonst sind die Artist-Felder {@code null}
	 * @param lastfmInfo gespeichertes JSON der Last.fm-Abfrage, roh
	 * @param aehnliche ähnliche Artists, absteigend nach Übereinstimmung
	 */
	public record ArtistDetails(int nid, String titel, boolean istArtist, @Nullable Integer djid, @Nullable String land,
			@Nullable Integer lastfmZeitstempel, @Nullable String lastfmInfo, List<Begriff> begriffe,
			List<Aehnlich> aehnliche) {
	}

	public record Begriff(int tid, int vid, String name, @Nullable String beschreibung, int gewicht, int vokabularGewicht) {
	}

	public record Aehnlich(double uebereinstimmung, int nid) {
	}
}
