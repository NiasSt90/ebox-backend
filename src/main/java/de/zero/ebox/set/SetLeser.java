package de.zero.ebox.set;

import static de.zero.ebox.db.legacy.Tables.COMMENTS;
import static de.zero.ebox.db.legacy.Tables.MISCHUNGXL_ARTIST_NODES;
import static de.zero.ebox.db.legacy.Tables.MISCHUNGXL_BOOKMARKS;
import static de.zero.ebox.db.legacy.Tables.MISCHUNGXL_LISTENING;
import static de.zero.ebox.db.legacy.Tables.MISCHUNGXL_LISTENING_LOG;
import static de.zero.ebox.db.legacy.Tables.MISCHUNGXL_NODES;
import static de.zero.ebox.db.legacy.Tables.MISCHUNGXL_NODES_TRACKS;
import static de.zero.ebox.db.legacy.Tables.NODE;
import static de.zero.ebox.db.legacy.Tables.NODEVOTE;
import static de.zero.ebox.db.legacy.Tables.NODE_REVISIONS;
import static de.zero.ebox.db.legacy.Tables.TERM_DATA;
import static de.zero.ebox.db.legacy.Tables.TERM_NODE;
import static de.zero.ebox.db.legacy.Tables.USERS;
import static de.zero.ebox.db.legacy.Tables.VOCABULARY;
import static org.jooq.impl.DSL.avg;
import static org.jooq.impl.DSL.count;
import static org.jooq.impl.DSL.any;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.max;
import static org.jooq.impl.DSL.rowNumber;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import de.zero.ebox.set.SetLesedaten.ArtistKurz;
import de.zero.ebox.set.SetLesedaten.Begriff;
import de.zero.ebox.set.SetLesedaten.Kommentar;
import de.zero.ebox.set.SetLesedaten.KommentarSicht;
import de.zero.ebox.set.SetLesedaten.SetDaten;
import de.zero.ebox.set.SetLesedaten.Track;
import de.zero.ebox.set.SetLesedaten.Vote;

/**
 * Lädt {@link SetLesedaten} für beliebig viele Nodes mit einer festen Zahl von Abfragen (eine je
 * Datenart), auch für alle aktiven Sets auf einmal.
 *
 * <p>Fachlich wie Drupals {@code node_load} + {@code mischungxl_load} ({@code mischungxlnode.php}),
 * {@code TracksDao::get_trackinfos}, {@code taxonomy_node_get_terms} und der Kommentar-Index von
 * Services; Abweichungen sind an den Feldern von {@link SetLesedaten} dokumentiert.
 */
@Service
public class SetLeser {

	/** Node-Typ der Sets. */
	public static final String TYP_SET = "mischungxl";

	/** Plays zählen erst, wenn sie älter sind ({@code MINIMUM_MINUTES_BETWEEN_PLAYS}). */
	static final int MINDESTPAUSE_SEKUNDEN = 20 * 60;

	private final DSLContext dsl;

	public SetLeser(DSLContext dsl) {
		this.dsl = dsl;
	}

	/**
	 * @param nids gesuchte Nodes; unbekannte fehlen im Ergebnis
	 * @param uid Nutzer, aus dessen Sicht gelesen wird (0 = anonym)
	 * @param kommentare welche Kommentare der Nutzer sieht
	 * @param jetzt aktuelle Zeit (Unix-Sekunden), Bezug für die Mindestpause der Plays
	 * @return nach nid
	 */
	@Transactional(readOnly = true)
	public Map<Integer, SetLesedaten> lade(Collection<Integer> nids, int uid, KommentarSicht kommentare, long jetzt) {
		Integer[] gesucht = new TreeSet<>(nids).toArray(Integer[]::new);
		if (gesucht.length == 0) {
			return Map.of();
		}
		List<Basis> basis = ladeBasis(gesucht);
		if (basis.isEmpty()) {
			return Map.of();
		}
		Integer[] vids = basis.stream().map(Basis::vid).toArray(Integer[]::new);
		Map<Integer, List<Begriff>> begriffe = ladeBegriffe(vids);

		Integer[] setNids = basis.stream().filter(b -> TYP_SET.equals(b.typ())).map(Basis::nid).toArray(Integer[]::new);
		Map<Integer, Record> setZeilen = ladeSetZeilen(setNids);
		Integer[] mitSetZeile = setZeilen.keySet().toArray(Integer[]::new);

		Map<Integer, ArtistKurz> artists = ladeArtists(setZeilen.values());
		Set<Integer> gemerkt = ladeBookmarks(mitSetZeile, uid);
		Map<Integer, Integer> zuletztGehoert = ladeZuletztGehoert(mitSetZeile, uid);
		Map<Integer, int[]> plays = ladePlays(mitSetZeile, uid, jetzt - MINDESTPAUSE_SEKUNDEN);
		Map<Integer, VoteSammlung> votes = ladeVotes(mitSetZeile, uid);
		Map<Integer, List<Track>> tracks = ladeTracks(mitSetZeile);
		Map<Integer, List<Kommentar>> kommentarListe = ladeKommentare(mitSetZeile, kommentare);

		Map<Integer, SetLesedaten> ergebnis = new LinkedHashMap<>();
		for (Basis b : basis) {
			Record zeile = setZeilen.get(b.nid());
			SetDaten set = null;
			if (zeile != null) {
				Integer[] artistnids = zeile.get(MISCHUNGXL_NODES.ARTISTNIDS);
				List<ArtistKurz> setArtists = artistnids == null ? List.of()
						: new LinkedHashSet<>(Arrays.stream(artistnids).filter(Objects::nonNull).toList()).stream()
								.map(nid -> artists.getOrDefault(nid, new ArtistKurz(nid, false, null, null, null, null)))
								.toList();
				VoteSammlung v = votes.getOrDefault(b.nid(), VoteSammlung.LEER);
				int[] p = plays.getOrDefault(b.nid(), new int[2]);
				set = new SetDaten(zeile.get(MISCHUNGXL_NODES.SETCREATED), zeile.get(MISCHUNGXL_NODES.FULLTITLE),
						zeile.get(MISCHUNGXL_NODES.REPLACETITLE), setArtists, gemerkt.contains(b.nid()),
						zuletztGehoert.get(b.nid()), p[0], p[1], v.votes(), v.meinVote(), v.schnitt(), v.anzahl(),
						tracks.getOrDefault(b.nid(), List.of()), kommentarListe.getOrDefault(b.nid(), List.of()));
			}
			ergebnis.put(b.nid(), new SetLesedaten(b.nid(), b.vid(), b.typ(), b.uid(), b.name(), b.status(), b.erstellt(),
					b.geaendert(), begriffe.getOrDefault(b.vid(), List.of()), set));
		}
		return ergebnis;
	}

	private record Basis(int nid, int vid, String typ, int uid, String name, int status, long erstellt, long geaendert) {
	}

	/** Wie {@code node_load}: nur Nodes mit Eigentümer und aktueller Revision. */
	private List<Basis> ladeBasis(Integer[] nids) {
		return dsl.select(NODE.NID, NODE.VID, NODE.TYPE, NODE.UID, USERS.NAME, NODE.STATUS, NODE.CREATED, NODE.CHANGED)
				.from(NODE)
				.join(USERS).on(USERS.UID.eq(NODE.UID))
				.join(NODE_REVISIONS).on(NODE_REVISIONS.VID.eq(NODE.VID))
				.where(NODE.NID.eq(any(nids)))
				.fetch(r -> new Basis(r.value1(), r.value2(), r.value3(), r.value4(), r.value5(), r.value6(),
						r.value7(), r.value8()));
	}

	private Map<Integer, List<Begriff>> ladeBegriffe(Integer[] vids) {
		Map<Integer, Map<Integer, Begriff>> jeRevision = new HashMap<>();
		dsl.select(TERM_NODE.VID, TERM_DATA.TID, TERM_DATA.VID, TERM_DATA.NAME, TERM_DATA.DESCRIPTION, TERM_DATA.WEIGHT,
						VOCABULARY.WEIGHT)
				.from(TERM_NODE)
				.join(TERM_DATA).on(TERM_DATA.TID.eq(TERM_NODE.TID))
				.join(VOCABULARY).on(VOCABULARY.VID.eq(TERM_DATA.VID))
				.where(TERM_NODE.VID.eq(any(vids)))
				.orderBy(TERM_NODE.VID, VOCABULARY.WEIGHT, TERM_DATA.WEIGHT, TERM_DATA.NAME)
				// wie das PHP-Array mit tid als Schlüssel: ein Begriff je tid, Position des ersten Auftretens
				.forEach(r -> jeRevision.computeIfAbsent(r.value1(), k -> new LinkedHashMap<>())
						.putIfAbsent(r.value2(), new Begriff(r.value2(), r.value3(), r.value4(), r.value5(),
								r.value6(), r.value7())));
		Map<Integer, List<Begriff>> ergebnis = new HashMap<>();
		jeRevision.forEach((vid, begriffe) -> ergebnis.put(vid, List.copyOf(begriffe.values())));
		return ergebnis;
	}

	private Map<Integer, Record> ladeSetZeilen(Integer[] nids) {
		Map<Integer, Record> zeilen = new HashMap<>();
		if (nids.length > 0) {
			dsl.select(MISCHUNGXL_NODES.NID, MISCHUNGXL_NODES.SETCREATED, MISCHUNGXL_NODES.FULLTITLE,
							MISCHUNGXL_NODES.REPLACETITLE, MISCHUNGXL_NODES.ARTISTNIDS)
					.from(MISCHUNGXL_NODES)
					.where(MISCHUNGXL_NODES.NID.eq(any(nids)))
					.forEach(r -> zeilen.put(r.value1(), r));
		}
		return zeilen;
	}

	/** Artist-Nodes (wie {@code node_load} + {@code mischungxl_artist_load}). */
	private Map<Integer, ArtistKurz> ladeArtists(Collection<Record> setZeilen) {
		Set<Integer> artistnids = new HashSet<>();
		for (Record zeile : setZeilen) {
			Integer[] nids = zeile.get(MISCHUNGXL_NODES.ARTISTNIDS);
			if (nids != null) {
				Arrays.stream(nids).filter(Objects::nonNull).forEach(artistnids::add);
			}
		}
		Map<Integer, ArtistKurz> ergebnis = new HashMap<>();
		if (artistnids.isEmpty()) {
			return ergebnis;
		}
		dsl.select(NODE.NID, MISCHUNGXL_ARTIST_NODES.DJID, NODE.TITLE, MISCHUNGXL_ARTIST_NODES.COUNTRY,
						MISCHUNGXL_ARTIST_NODES.LASTFM_ARTISTINFO_TIMESTAMP)
				.from(NODE)
				.join(USERS).on(USERS.UID.eq(NODE.UID))
				.join(NODE_REVISIONS).on(NODE_REVISIONS.VID.eq(NODE.VID))
				.leftJoin(MISCHUNGXL_ARTIST_NODES).on(MISCHUNGXL_ARTIST_NODES.NID.eq(NODE.NID))
				.where(NODE.NID.eq(any(artistnids.toArray(Integer[]::new))))
				.forEach(r -> ergebnis.put(r.value1(), new ArtistKurz(r.value1(), true, r.value2(), r.value3(), r.value4(),
						r.value5())));
		return ergebnis;
	}

	private Set<Integer> ladeBookmarks(Integer[] nids, int uid) {
		if (nids.length == 0) {
			return Set.of();
		}
		return new HashSet<>(dsl.select(MISCHUNGXL_BOOKMARKS.NID).from(MISCHUNGXL_BOOKMARKS)
				.where(MISCHUNGXL_BOOKMARKS.UID.eq(uid)).and(MISCHUNGXL_BOOKMARKS.NID.eq(any(nids)))
				.fetch(MISCHUNGXL_BOOKMARKS.NID));
	}

	private Map<Integer, Integer> ladeZuletztGehoert(Integer[] nids, int uid) {
		Map<Integer, Integer> ergebnis = new HashMap<>();
		if (nids.length > 0) {
			dsl.select(MISCHUNGXL_LISTENING_LOG.NID, max(MISCHUNGXL_LISTENING_LOG.TIMESTAMP))
					.from(MISCHUNGXL_LISTENING_LOG)
					.where(MISCHUNGXL_LISTENING_LOG.UID.eq(uid)).and(MISCHUNGXL_LISTENING_LOG.NID.eq(any(nids)))
					.groupBy(MISCHUNGXL_LISTENING_LOG.NID)
					.forEach(r -> {
						if (r.value2() != null) {
							ergebnis.put(r.value1(), r.value2());
						}
					});
		}
		return ergebnis;
	}

	/** @return je nid {Plays aller, eigene Plays}, jeweils nur bis {@code bis} */
	private Map<Integer, int[]> ladePlays(Integer[] nids, int uid, long bis) {
		Map<Integer, int[]> ergebnis = new HashMap<>();
		if (nids.length > 0) {
			dsl.select(MISCHUNGXL_LISTENING.NID, count(), count().filterWhere(MISCHUNGXL_LISTENING.UID.eq(uid)))
					.from(MISCHUNGXL_LISTENING)
					.where(MISCHUNGXL_LISTENING.NID.eq(any(nids))).and(MISCHUNGXL_LISTENING.TIMESTAMP.le((int) bis))
					.groupBy(MISCHUNGXL_LISTENING.NID)
					.forEach(r -> ergebnis.put(r.value1(), new int[] { r.value2(), r.value3() }));
		}
		return ergebnis;
	}

	private record VoteSammlung(List<Vote> votes, @Nullable Integer meinVote, @Nullable BigDecimal schnitt, long anzahl) {

		static final VoteSammlung LEER = new VoteSammlung(List.of(), null, null, 0);
	}

	/**
	 * Durchschnitt und Anzahl über alle Votes; die Liste nur mit vorhandenem Nutzer (Drupal: JOIN users).
	 */
	private Map<Integer, VoteSammlung> ladeVotes(Integer[] nids, int uid) {
		Map<Integer, VoteSammlung> ergebnis = new HashMap<>();
		if (nids.length == 0) {
			return ergebnis;
		}
		Map<Integer, List<Vote>> listen = new HashMap<>();
		Map<Integer, Integer> meine = new HashMap<>();
		dsl.select(NODEVOTE.NID, NODEVOTE.UID, USERS.NAME, NODEVOTE.VOTE, NODEVOTE.TIMESTAMP, USERS.UID)
				.from(NODEVOTE)
				.leftJoin(USERS).on(USERS.UID.eq(NODEVOTE.UID))
				.where(NODEVOTE.NID.eq(any(nids)))
				// Drupal sortiert nicht: Je nach Plan (Statistik) kommen die Votes in der physischen Reihenfolge
				// der Votes oder der Nutzer – die Reihenfolge ist undefiniert. Hier fest: Reihenfolge der Abgabe
				.orderBy(NODEVOTE.NID, field(name("nodevote", "ctid")))
				.forEach(r -> {
					if (r.value6() != null) {
						listen.computeIfAbsent(r.value1(), k -> new ArrayList<>())
								.add(new Vote(r.value2(), r.value3(), r.value4(), r.value5()));
					}
					if (r.value2() == uid) {
						meine.put(r.value1(), r.value4());
					}
				});
		dsl.select(NODEVOTE.NID, avg(NODEVOTE.VOTE), count(NODEVOTE.VOTE))
				.from(NODEVOTE)
				.where(NODEVOTE.NID.eq(any(nids)))
				.groupBy(NODEVOTE.NID)
				.forEach(r -> ergebnis.put(r.value1(), new VoteSammlung(List.copyOf(listen.getOrDefault(r.value1(), List.of())),
						meine.get(r.value1()), r.value2(), r.value3())));
		return ergebnis;
	}

	private Map<Integer, List<Track>> ladeTracks(Integer[] nids) {
		Map<Integer, List<Track>> ergebnis = new HashMap<>();
		if (nids.length > 0) {
			var t = MISCHUNGXL_NODES_TRACKS;
			dsl.select(t.NID, t.POS, t.FILEPATHRELATIVE, t.DOWNLOADFILENAME, t.FILESIZE, t.MP3DURATION, t.MP3FREQUENCY,
							t.MP3BITRATE, t.MP3MODE, t.ARTISTS, t.TITLE)
					.from(t)
					.where(t.NID.eq(any(nids)))
					.orderBy(t.NID, t.POS)
					.forEach(r -> ergebnis.computeIfAbsent(r.value1(), k -> new ArrayList<>())
							.add(new Track(r.value2(), r.value3(), r.value4(), r.value5(), r.value6(), r.value7(),
									r.value8(), r.value9(), r.value10(), r.value11())));
		}
		return ergebnis;
	}

	/**
	 * Neueste zuerst, höchstens {@link KommentarSicht#hoechstens()} je Set.
	 *
	 * <p><b>Behoben:</b> Drupals Services filtert für Nicht-Admins auf {@code status = 1}, in Drupal 6
	 * heißt das aber „unveröffentlicht“ ({@code COMMENT_PUBLISHED = 0}). Normale Nutzer sahen deshalb
	 * keine Kommentare; hier sehen sie die veröffentlichten.
	 */
	private Map<Integer, List<Kommentar>> ladeKommentare(Integer[] nids, KommentarSicht sicht) {
		Map<Integer, List<Kommentar>> ergebnis = new HashMap<>();
		if (nids.length == 0 || sicht.hoechstens() <= 0) {
			return ergebnis;
		}
		var c = COMMENTS;
		Condition bedingung = c.NID.eq(any(nids));
		if (!sicht.alleStatus()) {
			bedingung = bedingung.and(c.STATUS.eq((short) 0));
		}
		Field<Integer> rang = rowNumber().over().partitionBy(c.NID).orderBy(c.TIMESTAMP.desc()).as("rang");
		var auswahl = dsl.select(c.CID, c.PID, c.NID, c.UID, c.SUBJECT, c.COMMENT, c.TIMESTAMP, c.STATUS, c.FORMAT,
						c.THREAD, c.NAME, c.HOMEPAGE, rang)
				.from(c)
				.where(bedingung)
				.asTable("k");
		dsl.selectFrom(auswahl)
				.where(auswahl.field(rang).le(sicht.hoechstens()))
				.orderBy(auswahl.field(c.NID), auswahl.field(rang))
				.forEach(r -> ergebnis.computeIfAbsent(r.get(c.NID.getName(), Integer.class), k -> new ArrayList<>())
						.add(new Kommentar(r.get(c.CID.getName(), Integer.class), r.get(c.PID.getName(), Integer.class),
								r.get(c.NID.getName(), Integer.class), r.get(c.UID.getName(), Integer.class),
								r.get(c.SUBJECT.getName(), String.class), r.get(c.COMMENT.getName(), String.class),
								r.get(c.TIMESTAMP.getName(), Integer.class), r.get(c.STATUS.getName(), Integer.class),
								r.get(c.FORMAT.getName(), Integer.class), r.get(c.THREAD.getName(), String.class),
								r.get(c.NAME.getName(), String.class), r.get(c.HOMEPAGE.getName(), String.class))));
		return ergebnis;
	}
}
