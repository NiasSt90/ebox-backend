package de.zero.ebox.set;

import static de.zero.ebox.db.legacy.Tables.MISCHUNGXL_NODES;
import static de.zero.ebox.db.legacy.Tables.NODE;
import static de.zero.ebox.db.legacy.Tables.NODE_REVISIONS;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

import org.jooq.DSLContext;
import org.jooq.Record;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import de.zero.ebox.node.DrupalNodes;
import de.zero.ebox.set.SetAufbereitung.Eingabe;
import de.zero.ebox.set.SetAufbereitung.Ergebnis;
import de.zero.ebox.set.SetHerkunft.Herkunft;

/**
 * Schreibt Sets wie Drupals {@code node_save} mit den mischungxl-Hooks (Pflicht-Writes, E6-Spec): {@code node},
 * {@code node_revisions}, {@code mischungxl_nodes} ({@code need_update} ausdrücklich), Genres in {@code term_node},
 * {@code node_comment_statistics}, {@code node.changed} – ohne {@code url_alias} und <b>ohne je Dateien zu löschen</b>
 * (Drupal löscht sie beim Speichern mit status 0).
 */
@Service
public class SetSchreiber {

	/**
	 * @param genres vom Nutzer gewählte Genres (Vokabular Genres); nur ohne {@code genresVomArtist} wirksam
	 */
	public record NeuesSet(String titel, @Nullable String fulltitle, @Nullable LocalDate aufnahmedatum,
			List<String> artistnamen, boolean artistErkennungAus, boolean genresVomArtist, List<Integer> genres,
			String mxltype, String source, int uid, int status, Herkunft herkunft) {
	}

	private static final Logger log = LoggerFactory.getLogger(SetSchreiber.class);

	private final DSLContext dsl;

	private final DrupalNodes nodes;

	private final SetAufbereitung aufbereitung;

	private final SetHerkunft herkunft;

	private final DrupalVariablen variablen;

	public SetSchreiber(DSLContext dsl, DrupalNodes nodes, SetAufbereitung aufbereitung, SetHerkunft herkunft,
			DrupalVariablen variablen) {
		this.dsl = dsl;
		this.nodes = nodes;
		this.aufbereitung = aufbereitung;
		this.herkunft = herkunft;
		this.variablen = variablen;
	}

	/**
	 * Legt ein Set an (Aufbereitung inklusive). Mit status 0 ist es unfertig, bis es veröffentlicht wird.
	 *
	 * @return nid
	 * @throws UnbekannterArtistException bei unbekanntem Artist-Namen
	 */
	@Transactional
	public int anlegen(NeuesSet s) {
		Ergebnis e = aufbereitung.aufbereiten(new Eingabe(s.titel(), s.fulltitle(), 0, s.aufnahmedatum(), s.artistnamen(),
				List.of(), s.artistErkennungAus(), s.genresVomArtist()));
		int jetzt = jetzt();
		int nid = nodes.anlegen(DrupalNodes.Typ.SET, e.titel(), s.uid(), s.status(), jetzt);
		dsl.insertInto(MISCHUNGXL_NODES)
				.set(MISCHUNGXL_NODES.NID, nid).set(MISCHUNGXL_NODES.MXLTYPE, s.mxltype())
				.set(MISCHUNGXL_NODES.SOURCE, s.source())
				.set(MISCHUNGXL_NODES.SETCREATED, (int) e.setcreated()).set(MISCHUNGXL_NODES.FULLTITLE, e.fulltitle())
				.set(MISCHUNGXL_NODES.ARTISTNIDS, e.artistnids().toArray(Integer[]::new))
				.set(MISCHUNGXL_NODES.TAXONOMY_BY_DJ, s.genresVomArtist())
				.set(MISCHUNGXL_NODES.ARTISTDETECTION_DISABLED, (short) (s.artistErkennungAus() ? 1 : 0))
				.set(MISCHUNGXL_NODES.REPLACETITLE, e.replacetitle()).set(MISCHUNGXL_NODES.TAGGED, false)
				.set(MISCHUNGXL_NODES.NEED_UPDATE, e.artistErkennungOffen())
				.execute();
		genresSetzen(nid, e.genres() != null ? e.genres() : s.genres());
		herkunft.anlegen(nid, s.herkunft(), s.status() == 0);
		log.info("Set angelegt: nid {} ({}, status {})", nid, s.herkunft(), s.status());
		return nid;
	}

	/**
	 * Set-Aufbereitung eines gespeicherten Sets neu rechnen und speichern (Block A, nach Artist-Änderungen) – wie
	 * Drupals {@code node_save} eines geladenen Sets.
	 *
	 * @return Ergebnis; {@link Ergebnis#artistErkennungOffen()} lässt {@code need_update} stehen
	 * @throws IllegalArgumentException wenn es das Set nicht gibt
	 */
	@Transactional
	public Ergebnis neuAufbereiten(int nid) {
		Record r = dsl.select(NODE.TITLE, MISCHUNGXL_NODES.FULLTITLE, MISCHUNGXL_NODES.SETCREATED,
						MISCHUNGXL_NODES.ARTISTNIDS, MISCHUNGXL_NODES.ARTISTDETECTION_DISABLED, MISCHUNGXL_NODES.TAXONOMY_BY_DJ)
				.from(NODE).join(MISCHUNGXL_NODES).on(MISCHUNGXL_NODES.NID.eq(NODE.NID)).where(NODE.NID.eq(nid))
				.fetchOne();
		if (r == null) {
			throw new IllegalArgumentException("Kein Set: " + nid);
		}
		Integer setcreated = r.get(MISCHUNGXL_NODES.SETCREATED);
		// mischungxl_load füllt das Formularfeld aus dem gespeicherten Datum; fill_created_by_gui rechnet es auf Mitternacht
		LocalDate datum = setcreated != null && setcreated >= 10000
				? LocalDate.ofInstant(Instant.ofEpochSecond(setcreated), aufbereitung.zeitzone())
				: null;
		Integer[] artistnids = r.get(MISCHUNGXL_NODES.ARTISTNIDS);
		boolean genresVomArtist = Boolean.TRUE.equals(r.get(MISCHUNGXL_NODES.TAXONOMY_BY_DJ));
		Short aus = r.get(MISCHUNGXL_NODES.ARTISTDETECTION_DISABLED);
		Ergebnis e = aufbereitung.aufbereiten(new Eingabe(Objects.requireNonNullElse(r.get(NODE.TITLE), ""),
				r.get(MISCHUNGXL_NODES.FULLTITLE), 0, datum, List.of(),
				artistnids == null ? List.of() : java.util.Arrays.stream(artistnids).filter(Objects::nonNull).toList(),
				aus != null && aus == 1, genresVomArtist));
		speichern(nid, e);
		return e;
	}

	/**
	 * Änderung aus dem Bearbeiten-Dialog; {@code null} = unverändert. Ein neuer Titel ist auch der neue Originaltitel
	 * ({@code fulltitle}); ein Datum im Titel schlägt wie bei Drupal das Formulardatum.
	 */
	public record Bearbeitung(@Nullable String titel, @Nullable LocalDate aufnahmedatum, @Nullable List<String> artistnamen,
			@Nullable Boolean artistErkennungAus, @Nullable Boolean genresVomArtist, @Nullable List<Integer> genres) {
	}

	/**
	 * Set bearbeiten (Set-Pflege, E6/11): Aufbereitung mit den geänderten Angaben, danach wie {@link #neuAufbereiten}.
	 *
	 * @throws UnbekannterArtistException bei unbekanntem Artist-Namen
	 * @throws IllegalArgumentException wenn es das Set nicht gibt oder ein Genre nicht aus dem Vokabular Genres ist
	 */
	@Transactional
	public Ergebnis bearbeiten(int nid, Bearbeitung b) {
		Record r = dsl.select(NODE.TITLE, MISCHUNGXL_NODES.FULLTITLE, MISCHUNGXL_NODES.SETCREATED,
						MISCHUNGXL_NODES.ARTISTNIDS, MISCHUNGXL_NODES.ARTISTDETECTION_DISABLED, MISCHUNGXL_NODES.TAXONOMY_BY_DJ)
				.from(NODE).join(MISCHUNGXL_NODES).on(MISCHUNGXL_NODES.NID.eq(NODE.NID)).where(NODE.NID.eq(nid))
				.fetchOne();
		if (r == null) {
			throw new IllegalArgumentException("Kein Set: " + nid);
		}
		if (b.genres() != null) {
			pruefeGenres(b.genres());
		}
		Integer setcreated = r.get(MISCHUNGXL_NODES.SETCREATED);
		LocalDate datum = b.aufnahmedatum() != null ? b.aufnahmedatum()
				: setcreated != null && setcreated >= 10000
						? LocalDate.ofInstant(Instant.ofEpochSecond(setcreated), aufbereitung.zeitzone())
						: null;
		Integer[] artistnids = r.get(MISCHUNGXL_NODES.ARTISTNIDS);
		Short ausBisher = r.get(MISCHUNGXL_NODES.ARTISTDETECTION_DISABLED);
		boolean aus = b.artistErkennungAus() != null ? b.artistErkennungAus() : ausBisher != null && ausBisher == 1;
		boolean vomArtist = b.genresVomArtist() != null ? b.genresVomArtist()
				: Boolean.TRUE.equals(r.get(MISCHUNGXL_NODES.TAXONOMY_BY_DJ));
		Ergebnis e = aufbereitung.aufbereiten(new Eingabe(
				b.titel() != null ? b.titel() : Objects.requireNonNullElse(r.get(NODE.TITLE), ""),
				b.titel() != null ? b.titel() : r.get(MISCHUNGXL_NODES.FULLTITLE), 0, datum,
				b.artistnamen() != null ? b.artistnamen() : List.of(),
				artistnids == null ? List.of() : java.util.Arrays.stream(artistnids).filter(Objects::nonNull).toList(), aus,
				vomArtist));
		dsl.update(MISCHUNGXL_NODES).set(MISCHUNGXL_NODES.TAXONOMY_BY_DJ, vomArtist)
				.set(MISCHUNGXL_NODES.ARTISTDETECTION_DISABLED, (short) (aus ? 1 : 0)).where(MISCHUNGXL_NODES.NID.eq(nid))
				.execute();
		speichern(nid, e);
		if (e.genres() == null && b.genres() != null) {
			genresSetzen(nid, b.genres());
		}
		return e;
	}

	/** Alle tids müssen aus dem Vokabular Genres sein. */
	public void pruefeGenres(List<Integer> genres) {
		if (genres.isEmpty()) {
			return;
		}
		int gueltig = dsl.resultQuery("SELECT count(DISTINCT tid) FROM term_data WHERE vid = ? AND tid = ANY(?)",
				variablen.ganzzahl(DrupalVariablen.VOKABULAR_GENRES), (Object) genres.toArray(Integer[]::new))
				.fetchOne(0, Integer.class);
		if (gueltig != new java.util.HashSet<>(genres).size()) {
			throw new IllegalArgumentException("Unbekanntes Genre");
		}
	}

	/** Ergebnis einer Aufbereitung speichern ({@code mischungxl_update} + Titel + {@code node.changed}). */
	private void speichern(int nid, Ergebnis e) {
		int jetzt = jetzt();
		nodes.titelSetzen(nid, e.titel());
		dsl.update(NODE_REVISIONS).set(NODE_REVISIONS.TIMESTAMP, jetzt)
				.where(NODE_REVISIONS.NID.eq(nid), NODE_REVISIONS.VID.eq(dsl.select(NODE.VID).from(NODE).where(NODE.NID.eq(nid))))
				.execute();
		dsl.update(MISCHUNGXL_NODES)
				.set(MISCHUNGXL_NODES.SETCREATED, (int) e.setcreated()).set(MISCHUNGXL_NODES.FULLTITLE, e.fulltitle())
				.set(MISCHUNGXL_NODES.ARTISTNIDS, e.artistnids().toArray(Integer[]::new))
				.set(MISCHUNGXL_NODES.REPLACETITLE, e.replacetitle()).setNull(MISCHUNGXL_NODES.DJ)
				.set(MISCHUNGXL_NODES.TAGGED, false).set(MISCHUNGXL_NODES.NEED_UPDATE, e.artistErkennungOffen())
				.where(MISCHUNGXL_NODES.NID.eq(nid))
				.execute();
		if (e.genres() != null) {
			genresSetzen(nid, e.genres());
		}
		nodes.geaendert(nid, jetzt);
	}

	/**
	 * Status setzen; löscht nie Dateien. Veröffentlichen beendet „unfertig“.
	 *
	 * @return false, wenn es das Set nicht gibt
	 */
	@Transactional
	public boolean statusSetzen(int nid, int status) {
		int n = dsl.update(NODE).set(NODE.STATUS, status).set(NODE.CHANGED, jetzt())
				.where(NODE.NID.eq(nid), NODE.TYPE.eq("mischungxl")).execute();
		if (n > 0 && status == 1) {
			herkunft.veroeffentlicht(nid);
		}
		return n > 0;
	}

	/** Genres (nur Vokabular Genres) ersetzen; andere Terms, z. B. die Tags set/album/single, bleiben. */
	private void genresSetzen(int nid, List<Integer> genres) {
		int vokabular = variablen.ganzzahl(DrupalVariablen.VOKABULAR_GENRES);
		dsl.query("""
				DELETE FROM term_node tn USING node n, term_data td
				 WHERE n.nid = ? AND tn.vid = n.vid AND td.tid = tn.tid AND td.vid = ?""", nid, vokabular).execute();
		for (int tid : new java.util.LinkedHashSet<>(genres)) {
			dsl.query("INSERT INTO term_node (nid, vid, tid) SELECT nid, vid, ? FROM node WHERE nid = ?", tid, nid).execute();
		}
	}

	private static int jetzt() {
		return (int) Instant.now().getEpochSecond();
	}
}
