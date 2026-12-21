package de.zero.ebox.artist;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.jooq.DSLContext;
import org.jooq.Record;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import de.zero.ebox.node.DrupalNodes;
import de.zero.ebox.node.PhpText;
import de.zero.ebox.set.DrupalVariablen;

/**
 * Artist-Pflege (E6/13) wie Drupals Formular für {@code mischungxlartist} samt Hooks: Name und Aliases klein, Prüfung
 * wie {@code ArtistValidator}, bei geändertem Namen, Aliases oder Genres sofortiger Abgleich und neue Artist-Erkennung
 * der Sets. Genres und ähnliche Artists für den Dialog (E6/22); ähnliche nur lesend, wie Drupals Artist-Node.
 */
@Service
public class ArtistPflege {

	/** Eingabefehler eines Feldes. */
	public static class UngueltigException extends RuntimeException {

		private final String feld;

		UngueltigException(String feld, String meldung) {
			super(meldung);
			this.feld = feld;
		}

		public String feld() {
			return feld;
		}
	}

	/**
	 * Änderung; {@code null} = unverändert. {@code genres}: tids aus dem Vokabular Genres (ersetzt die Genres des Artists).
	 * {@code abgleich} = Abgleich beim nächsten Lauf von Block B.
	 */
	public record Aenderung(@Nullable String name, @Nullable List<String> aliases, @Nullable String artisttype,
			@Nullable String land, @Nullable String lastfmName, @Nullable List<Integer> genres, boolean abgleich) {

		public Aenderung(@Nullable String name, @Nullable List<String> aliases, @Nullable String artisttype,
				@Nullable String land, @Nullable String lastfmName, boolean abgleich) {
			this(name, aliases, artisttype, land, lastfmName, null, abgleich);
		}
	}

	private static final Set<String> TYPEN = Set.of("normal", "blacklisted");

	private final DSLContext dsl;

	private final ArtistAnlage anlage;

	private final DrupalNodes nodes;

	private final DrupalVariablen variablen;

	public ArtistPflege(DSLContext dsl, ArtistAnlage anlage, DrupalNodes nodes, DrupalVariablen variablen) {
		this.dsl = dsl;
		this.anlage = anlage;
		this.nodes = nodes;
		this.variablen = variablen;
	}

	/** Die Felder des Artist-Dialogs. */
	@Transactional(readOnly = true)
	public Optional<Map<String, @Nullable Object>> laden(int nid) {
		Record r = dsl.resultQuery("""
				SELECT an.nid, an.name, an.aliases, an.country, an.artisttype, an.lastfm_artistname, an.lastfm_nexttry,
				       an.lastfm_errorcount, an.djid
				  FROM mischungxl_artist_nodes an JOIN node n ON n.nid = an.nid WHERE an.nid = ?""", nid).fetchOne();
		if (r == null) {
			return Optional.empty();
		}
		Map<String, @Nullable Object> a = new LinkedHashMap<>();
		a.put("nid", r.get("nid", Integer.class));
		a.put("name", r.get("name", String.class));
		String[] aliases = r.get("aliases", String[].class);
		a.put("aliases", aliases == null ? List.of() : List.of(aliases));
		a.put("country", Objects.requireNonNullElse(r.get("country", String.class), ""));
		a.put("artisttype", r.get("artisttype", String.class));
		a.put("lastfm_artistname", Objects.requireNonNullElse(r.get("lastfm_artistname", String.class), ""));
		a.put("lastfm_nexttry", r.get("lastfm_nexttry", Integer.class));
		a.put("lastfm_errorcount", r.get("lastfm_errorcount", Integer.class));
		a.put("djid", r.get("djid", Integer.class));
		a.put("genres", genres(nid));
		a.put("similar_artists", dsl.resultQuery("""
				SELECT t.nid_dst AS nid, an.name, t.match FROM mischungxl_term_artist_artist t
				  JOIN mischungxl_artist_nodes an ON an.nid = t.nid_dst
				 WHERE t.nid_src = ? ORDER BY t.match DESC, an.name""", nid).fetch().stream()
				.map(s -> {
					Map<String, @Nullable Object> e = new LinkedHashMap<>();
					e.put("nid", s.get("nid", Integer.class));
					e.put("name", s.get("name", String.class));
					e.put("match", s.get("match", Double.class));
					return e;
				})
				.toList());
		return Optional.of(a);
	}

	/** tids des Artists aus dem Vokabular Genres, aufsteigend. */
	private List<Integer> genres(int nid) {
		return dsl.resultQuery("""
				SELECT DISTINCT tn.tid FROM term_node tn JOIN node n ON n.vid = tn.vid JOIN term_data td ON td.tid = tn.tid
				 WHERE n.nid = ? AND td.vid = ? ORDER BY tn.tid""", nid, genreVokabular()).fetch(0, Integer.class);
	}

	private int genreVokabular() {
		return variablen.ganzzahl(DrupalVariablen.VOKABULAR_GENRES);
	}

	/**
	 * @return nid des neuen Artists
	 * @throws UngueltigException wenn der Name nicht zulässig ist oder schon vergeben
	 */
	@Transactional
	public int anlegen(String name, int uid) {
		String n = name.strip();
		anlage.namePruefen(n).ifPresent(grund -> {
			throw new UngueltigException("name", grund);
		});
		return anlage.anlegen(n, uid, jetzt()).orElseThrow();
	}

	/**
	 * @return false, wenn es den Artist nicht gibt
	 * @throws UngueltigException bei unzulässigem Namen, Alias oder Typ
	 */
	@Transactional
	public boolean bearbeiten(int nid, Aenderung a) {
		Record alt = dsl.resultQuery("SELECT name, aliases, artisttype FROM mischungxl_artist_nodes WHERE nid = ?", nid)
				.fetchOne();
		if (alt == null) {
			return false;
		}
		String altName = alt.get("name", String.class);
		String[] altAliases = Objects.requireNonNullElse(alt.get("aliases", String[].class), new String[0]);
		String name = a.name() == null ? altName : PhpText.klein(a.name().strip());
		List<String> aliases = a.aliases() == null ? List.of(altAliases) : aliasesBereinigen(a.aliases());
		String typ = a.artisttype() == null ? alt.get("artisttype", String.class) : a.artisttype();
		if (!TYPEN.contains(typ)) {
			throw new UngueltigException("artisttype", "Typ normal oder blacklisted");
		}
		if (!name.equals(altName)) {
			pruefeName(nid, name, "name");
		}
		for (String alias : aliases) {
			if (!ArtistAnlage.zulaessigeZeichen(alias)) {
				throw new UngueltigException("aliases", "Alias „" + alias + "“ enthält unzulässige Zeichen");
			}
			if (!fremde(nid, alias).isEmpty()) {
				throw new UngueltigException("aliases", "Alias „" + alias + "“ gehört schon einem anderen Artist");
			}
		}
		boolean genresGeaendert = false;
		if (a.genres() != null) {
			Set<Integer> neu = new java.util.TreeSet<>(a.genres());
			pruefeGenres(neu);
			if (!neu.equals(new java.util.TreeSet<>(genres(nid)))) {
				genresSetzen(nid, neu);
				genresGeaendert = true;
			}
		}
		// artist_has_node_relevant_changes: Name, Aliases oder Genres (TaxonomyManager::genre_terms_changed)
		boolean relevant = !name.equals(altName) || !new LinkedHashSet<>(aliases).equals(new LinkedHashSet<>(List.of(altAliases)))
				|| genresGeaendert;
		int jetzt = jetzt();
		dsl.query("""
				UPDATE mischungxl_artist_nodes SET name = ?, aliases = ?, artisttype = ?,
				       country = coalesce(?, country), lastfm_artistname = coalesce(?, lastfm_artistname)
				 WHERE nid = ?""", name, aliases.toArray(String[]::new), typ, a.land(), a.lastfmName(), nid).execute();
		if (relevant || a.abgleich()) {
			// artistnode_markArtistNodeForLastFMFetchIfChanged
			dsl.query("UPDATE mischungxl_artist_nodes SET lastfm_errorcount = 0, lastfm_nexttry = 0 WHERE nid = ?", nid).execute();
		}
		nodes.titelSetzen(nid, name);
		nodes.geaendert(nid, jetzt);
		if (relevant || !"normal".equals(typ)) {
			// artistnode_markNodesForArtistDetection
			dsl.query("SELECT public.mxl_setze_nodes_auf_redetect_artist(?)", nid).execute();
		}
		return true;
	}

	private void pruefeGenres(Set<Integer> genres) {
		if (genres.isEmpty()) {
			return;
		}
		Integer gueltig = dsl.resultQuery("SELECT count(*) FROM term_data WHERE vid = ? AND tid = ANY(?)", genreVokabular(),
				(Object) genres.toArray(Integer[]::new)).fetchOne(0, Integer.class);
		if (gueltig == null || gueltig != genres.size()) {
			throw new UngueltigException("genres", "Unbekanntes Genre");
		}
	}

	/** Genres (nur Vokabular Genres) ersetzen; andere Terms des Artists bleiben. */
	private void genresSetzen(int nid, Set<Integer> genres) {
		dsl.query("""
				DELETE FROM term_node tn USING node n, term_data td
				 WHERE n.nid = ? AND tn.vid = n.vid AND td.tid = tn.tid AND td.vid = ?""", nid, genreVokabular()).execute();
		for (int tid : genres) {
			dsl.query("INSERT INTO term_node (nid, vid, tid) SELECT nid, vid, ? FROM node WHERE nid = ?", tid, nid).execute();
		}
	}

	private void pruefeName(int nid, String name, String feld) {
		Optional<String> grund = anlage.namePruefen(name);
		if (grund.isPresent() && !(fremde(nid, name).isEmpty() && grund.get().contains("existiert bereits"))) {
			throw new UngueltigException(feld, grund.get());
		}
	}

	/** Artists außer {@code nid} mit diesem Namen oder Alias. */
	private List<Integer> fremde(int nid, String name) {
		List<Integer> fremde = new ArrayList<>(anlage.artistsMitName(name));
		fremde.remove(Integer.valueOf(nid));
		return fremde;
	}

	private static List<String> aliasesBereinigen(List<String> aliases) {
		return List.copyOf(new LinkedHashSet<>(aliases.stream().map(String::strip).filter(s -> !s.isEmpty())
				.map(PhpText::klein).toList()));
	}

	private static int jetzt() {
		return (int) Instant.now().getEpochSecond();
	}
}
